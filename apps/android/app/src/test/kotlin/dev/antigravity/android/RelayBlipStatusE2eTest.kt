package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.roundToIntRect
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The header and the rows of Home name the same state while the relay drops, and none needs a tap to recover. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class RelayBlipStatusE2eTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var rootView: View

    private val hostId = "host-relay-blip"
    private val cid = "cas-relay-blip"
    private val index = 4

    @Volatile private var isTunnelUp = true

    /** The host answers, but without the step that was approved. */
    @Volatile private var isOutcomeMissing = false
    private val writes = AtomicInteger()

    /** Holds the read that follows the recovery open. That read then fails. */
    private val firstCheck = CompletableDeferred<Unit>()
    private val checks = AtomicInteger()

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        when {
            path.endsWith("/ListInstances") ->
                respond("""[[["$hostId",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, headers)
            path.endsWith("/ProxyCommand") && "HandleCascadeUserInteraction" in body -> {
                writes.incrementAndGet()
                isTunnelUp = false
                respond(TUNNEL_DOWN, HttpStatusCode.BadRequest, headers)
            }
            !isTunnelUp -> respond(TUNNEL_DOWN, HttpStatusCode.BadRequest, headers)
            path.endsWith("/StreamProxyCommand") && "StreamAgentStateUpdates" in body -> {
                if (writes.get() > 0 && checks.incrementAndGet() == 1) {
                    firstCheck.await()
                    respond("", HttpStatusCode.GatewayTimeout)
                } else if (writes.get() > 0 && isOutcomeMissing) {
                    respond("", HttpStatusCode.GatewayTimeout)
                } else {
                    respond(stepFrame(if (writes.get() > 0) "DONE" else "WAITING"), HttpStatusCode.OK, headers)
                }
            }
            path.endsWith("/ProxyCommand") -> respond(
                """["${base64("""{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray())}",[["content-type","application/json"]]]""",
                HttpStatusCode.OK, headers,
            )
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun stepFrame(status: String): String {
        val update = """{"cascadeId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$index],"steps":[""" +
            """{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_$status","runCommand":{"commandLine":"git status"}}""" +
            """],"totalLength":${index + 1}}}}"""
        return """[["${base64(ConnectEnvelope.encode(update.encodeToByteArray()))}",[["content-type","application/connect+json"]]]]"""
    }

    private fun waitingCoordinator(): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = true,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(engine),
                )
            },
        )
        runBlocking {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
                startSummaryStream = false,
            )
            coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostId, "Demo-Mac"))
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cid, title = "Deploy to staging", workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.WAITING, stepCount = index + 1, originInstanceUuid = hostId, originHostName = "Demo-Mac",
                ),
            )
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    CascadeStep(
                        cascadeId = cid, stepIndex = index, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.WAITING,
                        runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "git status", cwd = "/Users/dev/demo-repo"),
                        requestedInteraction = RequestedInteraction(
                            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                            runCommand = RunCommandInteractionSpec(proposedCommandLine = "git status", cwd = "/Users/dev/demo-repo"),
                        ),
                    ),
                ),
            )
        }
        return coordinator
    }

    private fun AntigravityCoreCoordinator.loseTheApprovalAnswer() = runBlocking {
        val sent = runCatching { resolveWaitingInteraction(cascadeId = cid, stepIndex = index, decision = InteractionDecision.AllowOnce) }
        assertTrue(sent.isFailure)
        assertTrue(cid in pendingApprovalChecks.value)
    }

    private fun shows(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun capsuleSays(state: String) =
        composeRule.onAllNodes(hasTestTag("host-switcher-pill") and hasStateDescription(state)).fetchSemanticsNodes().isNotEmpty()
    /** The running clock of the row, or nothing when it has none. */
    private fun runningTime(): String = composeRule.onAllNodesWithTag("row-time-$cid", useUnmergedTree = true).fetchSemanticsNodes()
        .joinToString { node -> node.config[SemanticsProperties.Text].joinToString("") { it.text } }

    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun headerAndApprovalRowAgreeWhileTheRelayDropsAndTheApprovalSettlesByItself() {
        val coordinator = waitingCoordinator()
        try {
            composeRule.setContent {
                AntigravityTheme(darkTheme = false) {
                    AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
                }
            }
            composeRule.onNodeWithText("Deploy to staging", useUnmergedTree = true).assertIsDisplayed()

            coordinator.loseTheApprovalAnswer()
            // The capsule only shows the name and a ring, and says the word aloud.
            composeRule.waitUntil(10_000L) { capsuleSays("Reconnecting") && has("host-switcher-loading-indicator") && shows("Reconnecting") }
            assertTrue(shows("Demo-Mac") && !has("host-switcher-word"))
            assertTrue(!shows("Check status") && !shows("Host offline") && !shows("Approval unconfirmed"))

            isTunnelUp = true
            composeRule.waitUntil(20_000L) { has("home-check-approval-spinner-$cid") }
            assertTrue(shows("Checking approval…"))
            composeRule.onNodeWithTag("home-check-approval-spinner-$cid")
                .assertIsNotEnabled()
                .assertTextEquals("Check status")
                .assert(hasStateDescription("Working"))
            composeRule.waitUntil(10_000L) { !capsuleSays("Reconnecting") && !has("host-switcher-loading-indicator") && !shows("Reconnecting") }

            firstCheck.complete(Unit)
            composeRule.waitUntil(20_000L) { cid !in coordinator.pendingApprovalChecks.value }
            composeRule.waitUntil(10_000L) { !has("home-check-approval-spinner-$cid") && !shows("Check status") }
            assertEquals("An unconfirmed approval must never be sent a second time", 1, writes.get())
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    /** Endless animations only run in a test that moves the clock itself. */
    private fun advanceUntil(condition: () -> Boolean) = composeRule.waitUntil(10_000L) {
        composeRule.mainClock.advanceTimeByFrame()
        condition()
    }

    /** Draws the settled row now and a moment later. Only its ring can still move. */
    private fun isRingTurning(row: String): Boolean {
        composeRule.mainClock.advanceTimeBy(1_000L)
        val bounds = composeRule.onNodeWithTag(row).fetchSemanticsNode().boundsInRoot.roundToIntRect()
        fun draw(): IntArray {
            val screen = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
            composeRule.runOnUiThread { rootView.draw(Canvas(screen)) }
            return IntArray(bounds.width * bounds.height).also {
                screen.getPixels(it, 0, bounds.width, bounds.left, bounds.top, bounds.width, bounds.height)
            }
        }
        val now = draw()
        composeRule.mainClock.advanceTimeBy(300L)
        return !now.contentEquals(draw())
    }

    @Test
    fun aRunningRowKeepsTurningWhileReconnectingAndShowsMutedDotWhenOffline() {
        val coordinator = waitingCoordinator()
        val row = "home-running-item-$cid"
        val ring = "home-running-ring-$cid"
        val dot = "home-running-dot-$cid"
        try {
            coordinator.conversationSyncStore.updateSummaries { rows ->
                rows.map { it.copy(status = CortexStepStatus.IN_PROGRESS, statusSubtitle = "", updatedAtEpochMs = System.currentTimeMillis() - 5 * 60_000L) }
            }
            coordinator.chatStore.applyLiveSteps(
                cid,
                listOf(
                    CascadeStep(
                        cascadeId = cid, stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE,
                        createdAtEpochMs = System.currentTimeMillis() - 7 * 60_000L,
                    ),
                    CascadeStep(cascadeId = cid, stepIndex = index, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.IN_PROGRESS),
                ),
            )
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                rootView = LocalView.current
                AntigravityTheme(darkTheme = false) {
                    AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
                }
            }
            advanceUntil { has(row) && shows("Working…") && runningTime().startsWith("7:") }
            assertTrue(has(ring) && !has(dot))
            assertTrue(isRingTurning(row))

            isTunnelUp = false
            coordinator.hostSyncHealthTracker.recordHostListOfflineHint(hostId)
            advanceUntil { shows("Updated 5m ago · Syncing") }
            assertTrue(has(row) && !shows("Working…") && runningTime().isEmpty())
            assertTrue(has(ring) && !has(dot))
            assertTrue(isRingTurning(row))

            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            advanceUntil { shows("Last synced while running") && has(dot) && !has(ring) }
            assertTrue(has(row) && !shows("Working…") && runningTime().isEmpty())
            assertFalse(isRingTurning(row))

            isTunnelUp = true
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Satisfied(interfaceFingerprint = "wifi", isExpensive = false, isConstrained = false))
            advanceUntil { has(ring) && !has(dot) }
            assertTrue(isRingTurning(row))
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun runningOverflowDisclosureShowsMutedDotWhenHiddenRowsAreOfflineAndTurnsAgainOnRecovery() {
        val coordinator = waitingCoordinator()
        val overflow = "home-running-overflow"
        val overflowRing = "home-running-overflow-ring"
        val overflowDot = "home-running-overflow-dot"
        try {
            val baseTime = System.currentTimeMillis() - 5 * 60_000L
            coordinator.conversationSyncStore.updateSummaries { _ ->
                (1..5).map { idx ->
                    CascadeSummary(
                        cascadeId = "cas-run-overflow-$idx",
                        title = "Running task $idx",
                        workspaceUri = "file:///Users/dev/sample-app",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = idx,
                        updatedAtEpochMs = baseTime + idx * 1_000L,
                        originInstanceUuid = hostId,
                        originHostName = "Demo-Mac",
                    )
                }
            }
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                rootView = LocalView.current
                AntigravityTheme(darkTheme = false) {
                    AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
                }
            }
            advanceUntil { has(overflow) && has(overflowRing) && !has(overflowDot) }
            assertTrue(isRingTurning(overflow))

            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            advanceUntil { has(overflow) && has(overflowDot) && !has(overflowRing) }
            assertFalse(isRingTurning(overflow))

            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Satisfied(interfaceFingerprint = "wifi", isExpensive = false, isConstrained = false))
            advanceUntil { has(overflow) && has(overflowRing) && !has(overflowDot) }
            assertTrue(isRingTurning(overflow))
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    @Test
    fun chatSaysWhatHappensToAnUnconfirmedApprovalAndWhyACheckFailed() {
        val coordinator = waitingCoordinator()
        try {
            coordinator.chatStore.setActiveCascade(cid)
            composeRule.setContent {
                AntigravityTheme(darkTheme = false) {
                    CascadeChatScreen(
                        coordinator = coordinator, onBack = {}, onOpenDiffReview = {}, onOpenPlanReview = {},
                        onOpenAddContext = {}, onOpenModelAndMode = {}, onOpenOverview = {}, onOpenSideQuestion = {},
                        onOpenSwarmBoard = {}, onOpenVoiceMode = {}, onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
            val check = composeRule.onNodeWithTag("btn-chat-check-approval")
            check.assertDoesNotExist()

            isOutcomeMissing = true
            firstCheck.complete(Unit)
            coordinator.loseTheApprovalAnswer()
            composeRule.waitUntil(10_000L) { shows("Reconnecting · Checks again once connected") }
            check.assertIsNotEnabled()

            isTunnelUp = true
            // The automatic checks stay quiet about their failures. Only the user's own check says why it did not help.
            composeRule.waitUntil(30_000L) {
                if (shows("Approval unconfirmed · Check status")) check.performClick()
                shows("Couldn’t check · No answer from Demo-Mac yet · Check status")
            }

            isOutcomeMissing = false
            composeRule.waitUntil(20_000L) {
                if (shows("Couldn’t check · No answer from Demo-Mac yet · Check status")) check.performClick()
                cid !in coordinator.pendingApprovalChecks.value
            }
            composeRule.waitUntil(10_000L) { !has("btn-chat-check-approval") }
            assertEquals("An unconfirmed approval must never be sent a second time", 1, writes.get())
        } finally {
            runBlocking { coordinator.close() }
        }
    }
}

private const val TUNNEL_DOWN =
    """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""
