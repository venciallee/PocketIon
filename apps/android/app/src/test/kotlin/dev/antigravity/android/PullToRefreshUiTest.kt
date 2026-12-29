package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.review.ArtifactsSheet
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** What a pull on Home and in Artifacts shows while it works, and how it ends. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class PullToRefreshUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val isFailing = AtomicBoolean(false)
    private val calls = AtomicInteger()

    private val writtenNote = CascadeStep(
        cascadeId = CONVERSATION,
        stepIndex = 0,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.DONE,
        codeAction = CodeActionPayload(
            targetFileUri = "file:///Users/dev/demo/notes.md",
            description = "Notes",
            additions = 1,
            deletions = 0,
            isArtifactFile = true,
            fileContent = "Notes",
        ),
    )

    private fun withComputer(content: @Composable (AntigravityCoreCoordinator) -> Unit, test: (AntigravityCoreCoordinator) -> Unit) {
        val coordinator = coordinator()
        try {
            runBlocking {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$HOST_ID",
                    sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                    authUser = "0",
                    resolvedInstanceUuid = HOST_ID,
                    relayApiKey = "AI" + "zaSyPULLTOREFRESHUI00000000000000",
                    startSummaryStream = false,
                )
                coordinator.syncSelectedHostScope(AgentsHostFilterScope.LocalHost(HOST_ID, "MacBook Pro"))
            }
            coordinator.chatStore.setActiveCascade(CONVERSATION)
            coordinator.chatStore.applyLiveSteps(CONVERSATION, listOf(writtenNote))
            composeRule.setContent { AntigravityTheme { content(coordinator) } }
            composeRule.waitForIdle()
            test(coordinator)
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    private fun pull(tag: String) {
        composeRule.onNodeWithTag(tag).performTouchInput {
            // The box in a sheet is only as high as its rows, the finger goes further.
            swipeDown(startY = height * 0.2f, endY = height * 0.2f + 400.dp.toPx(), durationMillis = 300)
        }
    }

    /** The start of a session goes on in the background. Until then a count says nothing. */
    private fun untilNobodyAsks() = runBlocking {
        withTimeout(WAIT_MS) {
            do {
                val before = calls.get()
                delay(300)
            } while (calls.get() != before)
        }
    }

    private fun isRingThere() = listOf("Refreshing", "Pull to refresh").any {
        composeRule.onAllNodesWithContentDescription(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun aFailedPullOnHomeEndsAndOffersToTryAgain() = withComputer({ Home(it) }) { coordinator ->
        isFailing.set(true)
        pull(HOME)
        composeRule.waitUntil(WAIT_MS) { coordinator.currentActionFeedback.value != null }
        assertEquals("Couldn’t refresh", coordinator.currentActionFeedback.value?.textEn)
        assertEquals("Retry", coordinator.currentActionFeedback.value?.action?.labelEn)
        composeRule.waitUntil(WAIT_MS) { !isRingThere() }
    }

    @Test
    fun aPullWithoutANetworkLetsTheRingGoAtOnce() = withComputer({ Home(it) }) { coordinator ->
        coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        composeRule.waitForIdle()
        untilNobodyAsks()
        val callsBefore = calls.get()
        val home = composeRule.onNodeWithTag(HOME)
        home.performTouchInput {
            down(Offset(centerX, height * 0.2f))
            repeat(10) { moveBy(Offset(0f, 40.dp.toPx())) }
        }
        assertTrue("the ring follows the finger", isRingThere())
        home.performTouchInput { up() }
        composeRule.waitUntil(1_000L) { !isRingThere() }
        untilNobodyAsks()
        assertNull(coordinator.currentActionFeedback.value)
        assertEquals(callsBefore, calls.get())
    }

    @Test
    fun artifactsCanBePulledAndSayWhenThatFailed() = withComputer({ Artifacts(it) }) { coordinator ->
        composeRule.waitUntil(WAIT_MS) {
            runCatching {
                composeRule.onNodeWithTag(ARTIFACTS).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag(ARTIFACTS).assertIsDisplayed()
        // The sheet asks by itself when it opens.
        composeRule.waitUntil(WAIT_MS) { calls.get() > 0 }
        untilNobodyAsks()
        val callsBefore = calls.get()
        isFailing.set(true)
        pull(ARTIFACTS)
        // In the last row of the sheet. A toast would wait until the sheet is closed.
        composeRule.waitUntil(WAIT_MS) { composeRule.onAllNodesWithTag(LAST_ROW_RETRY).fetchSemanticsNodes().isNotEmpty() }
        assertNull(coordinator.currentActionFeedback.value)
        assertTrue(calls.get() > callsBefore)
        composeRule.waitUntil(WAIT_MS) { !isRingThere() }
    }

    @Composable
    private fun Home(coordinator: AntigravityCoreCoordinator) =
        AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})

    @Composable
    private fun Artifacts(coordinator: AntigravityCoreCoordinator) {
        ArtifactsSheet(coordinator = coordinator, onDismiss = {})
    }

    private fun coordinator(): AntigravityCoreCoordinator {
        val engine = MockEngine { request ->
            val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            if (!request.url.encodedPath.endsWith("/ProxyCommand")) return@MockEngine respond(INSTANCES, HttpStatusCode.OK, jspb)
            calls.incrementAndGet()
            if (isFailing.get()) return@MockEngine respond("failed", HttpStatusCode.InternalServerError)
            respond("""["${"{}".encodeToByteArray().encodeBase64()}",[]]""", HttpStatusCode.OK, jspb)
        }
        return AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        )
    }

    private companion object {
        const val HOME = "home-pull-refresh"
        const val ARTIFACTS = "artifacts-pull-refresh"
        const val LAST_ROW_RETRY = "btn-sheet-last-row-retry"
        const val CONVERSATION = "cas-pull"
        const val HOST_ID = "host-pull-to-refresh"
        const val INSTANCES = """[[["$HOST_ID",["MacBook Pro","2.42.0",true],1,[1794406100,0]]],5]"""
        const val WAIT_MS = 10_000L
    }
}
