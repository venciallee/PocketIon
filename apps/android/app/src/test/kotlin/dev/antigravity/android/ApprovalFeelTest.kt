package dev.antigravity.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.haptics.LocalAntigravityHaptics
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import java.time.Duration
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/** Allow is felt when it is known how it ended, and when it was this phone that ended it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ApprovalFeelTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val haptics = HapticsSpy()

    private var answer = "{}"
    private var answerStatus = HttpStatusCode.OK

    /** What the computer says about the command once it had an answer. */
    private var statusAfterwards = "DONE"
    private val isAnswered = CompletableDeferred<Unit>()
    private val writes = AtomicInteger()
    private val readsAfterwards = AtomicInteger()

    private val computer = MockEngine { request ->
        val path = request.url.encodedPath
        val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        when {
            path.endsWith("/ListInstances") ->
                respond("""[[["$HOST",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, headers)
            path.endsWith("/ProxyCommand") && "HandleCascadeUserInteraction" in body -> {
                writes.incrementAndGet()
                isAnswered.await()
                if (answerStatus == HttpStatusCode.OK) respond(proxied(answer), answerStatus, headers) else respond(answer, answerStatus, headers)
            }
            path.endsWith("/StreamProxyCommand") && "StreamAgentStateUpdates" in body -> {
                if (isAnswered.isCompleted) readsAfterwards.incrementAndGet()
                respond(stepFrame(if (isAnswered.isCompleted) statusAfterwards else "WAITING"), HttpStatusCode.OK, headers)
            }
            path.endsWith("/ProxyCommand") -> {
                if (isAnswered.isCompleted) readsAfterwards.incrementAndGet()
                respond(proxied("""{"workspaceInfos":[],"trajectorySummaries":{}}"""), HttpStatusCode.OK, headers)
            }
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun proxied(json: String) = """["${base64(json.encodeToByteArray())}",[["content-type","application/json"]]]"""

    private fun stepFrame(status: String): String {
        val update = """{"cascadeId":"$CHAT","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$INDEX],"steps":[""" +
            """{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_$status","runCommand":{"commandLine":"git status"}}""" +
            """],"totalLength":${INDEX + 1}}}}"""
        return """[["${base64(ConnectEnvelope.encode(update.encodeToByteArray()))}",[["content-type","application/connect+json"]]]]"""
    }

    private val coordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
        clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
            AntigravityKmpRpcClient(
                host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(computer),
            )
        },
    )

    @After
    fun close() {
        isAnswered.complete(Unit)
        runBlocking { coordinator.close() }
    }

    private fun openWaitingChat() {
        runBlocking {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$HOST",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
                startSummaryStream = false,
            )
            coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(HOST, "Demo-Mac"))
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CHAT, title = "Deploy to staging", workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.WAITING, stepCount = INDEX + 1, originInstanceUuid = HOST, originHostName = "Demo-Mac",
                ),
            )
            coordinator.chatStore.applyLiveSteps(
                CHAT,
                listOf(
                    CascadeStep(
                        cascadeId = CHAT, stepIndex = INDEX, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.WAITING,
                        runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "git status", cwd = "/Users/dev/demo-repo"),
                        requestedInteraction = RequestedInteraction(
                            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                            runCommand = RunCommandInteractionSpec(proposedCommandLine = "git status", cwd = "/Users/dev/demo-repo"),
                        ),
                    ),
                ),
            )
        }
        coordinator.chatStore.setActiveCascade(CHAT)
        composeRule.setContent {
            CompositionLocalProvider(LocalAntigravityHaptics provides haptics) {
                AntigravityTheme(darkTheme = false) {
                    CascadeChatScreen(
                        coordinator = coordinator, onBack = {}, onOpenDiffReview = {}, onOpenPlanReview = {},
                        onOpenAddContext = {}, onOpenModelAndMode = {}, onOpenOverview = {}, onOpenSideQuestion = {},
                        onOpenSwarmBoard = {}, onOpenVoiceMode = {}, onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
        }
        composeRule.waitUntil(WAIT_MS) { has(ALLOW) }
    }

    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Taps Allow. The computer answers once the wait shows. */
    private fun allow() {
        openWaitingChat()
        composeRule.onNodeWithTag(ALLOW).performClick()
        composeRule.waitUntil(WAIT_MS) { writes.get() == 1 }
        assertEquals("a tap on a button", emptyList<String>(), haptics.felt)
        ShadowSystemClock.advanceBy(Duration.ofMillis(UeSpec.Wait.SHOW))
        isAnswered.complete(Unit)
    }

    private fun assertFelt(vararg expected: String) {
        composeRule.waitForIdle()
        assertEquals(expected.toList(), haptics.felt)
    }

    @Test
    fun `an answer that arrived is felt after a wait`() {
        allow()
        composeRule.waitUntil(WAIT_MS) { haptics.felt.isNotEmpty() }
        assertFelt("worked")
    }

    @Test
    fun `an answer the computer refuses is felt`() {
        answerStatus = HttpStatusCode.BadRequest
        answer = """[3,"refused"]"""
        statusAfterwards = "WAITING"
        allow()
        composeRule.waitUntil(WAIT_MS) { haptics.felt.isNotEmpty() }
        assertFelt("failed")
    }

    @Test
    fun `an answer that may have arrived is not felt`() {
        answerStatus = HttpStatusCode.GatewayTimeout
        answer = ""
        allow()
        composeRule.waitUntil(WAIT_MS) { has("btn-chat-check-approval") }
        assertTrue(CHAT in coordinator.pendingApprovalChecks.value)
        assertTrue("it is silent because nobody knows, not because the computer is gone", coordinator.isComputerThere)
        assertFelt()
    }

    @Test
    fun `an answer to a request that was settled on the computer is not felt`() {
        answerStatus = HttpStatusCode.InternalServerError
        answer = """[2,"input not registered for step $INDEX (error ID: made-up)"]"""
        allow()
        // The chat reads what became of it once the answer is dealt with.
        composeRule.waitUntil(WAIT_MS) { readsAfterwards.get() > 0 && !has(ALLOW) }
        assertFelt()
    }

    private companion object {
        const val HOST = "host-approval-feel"
        const val CHAT = "cas-approval-feel"
        const val INDEX = 4
        const val ALLOW = "btn-generic-gate-allow-$INDEX"
        const val WAIT_MS = 20_000L
    }
}
