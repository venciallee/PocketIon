package dev.antigravity.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.WORKING_RING_TEST_TAG
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.MissingConversationListNotice
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

/** The desktop is online and sends its projects, but its conversation list does not load at first. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MissingConversationListNoticeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val isListFailing = AtomicBoolean(true)

    @Test
    fun retryAsksOnceAndShowsThatItWorksInItsPlace() {
        var isReloading by mutableStateOf(false)
        var retries = 0
        composeRule.setContent {
            AntigravityTheme {
                MissingConversationListNotice(
                    isReloading = isReloading,
                    onRetry = {
                        retries += 1
                        isReloading = true
                    },
                )
            }
        }
        val retry = composeRule.onNodeWithTag(RETRY)
        val buttonBefore = retry.getUnclippedBoundsInRoot()
        val noticeBefore = composeRule.onNodeWithTag(NOTICE).getUnclippedBoundsInRoot()
        retry.assertTouchHeightIsEqualTo(48.dp).performClick()

        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(UeSpec.Wait.SHOW + 100)
        composeRule.onNodeWithTag(WORKING_RING_TEST_TAG, useUnmergedTree = true).assertExists()
        retry
            .assertIsNotEnabled()
            .assertTouchHeightIsEqualTo(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Loading conversations"))
            .performClick()
        assertEquals(buttonBefore, retry.getUnclippedBoundsInRoot())
        assertEquals(noticeBefore, composeRule.onNodeWithTag(NOTICE).assertIsDisplayed().getUnclippedBoundsInRoot())
        assertEquals(1, retries)
    }

    @Test
    fun homeSaysThatTheListIsMissingUntilItArrives() {
        val coordinator = coordinator()
        try {
            runBlocking {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$HOST_ID",
                    sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                    authUser = "0",
                    resolvedInstanceUuid = HOST_ID,
                    relayApiKey = "AI" + "zaSyMISSINGLISTNOTICE0000000000000",
                    startSummaryStream = false,
                )
                coordinator.syncSelectedHostScope(HOST_SCOPE)
                coordinator.refreshWorkspacesAndSummaries(hostScope = HOST_SCOPE, skipRelayListRefresh = true)
            }
            composeRule.setContent {
                AntigravityTheme {
                    AgentsHomeScreen(
                        coordinator = coordinator,
                        onOpenSidebar = {},
                        onOpenConversation = {},
                    )
                }
            }
            composeRule.onNodeWithTag(NOTICE).assertIsDisplayed()

            isListFailing.set(false)
            composeRule.onNodeWithTag(RETRY).performClick()

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                composeRule.onAllNodesWithTag(NOTICE).fetchSemanticsNodes().isEmpty()
            }
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    private fun coordinator(): AntigravityCoreCoordinator {
        val engine = MockEngine { request ->
            val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            if (!request.url.encodedPath.endsWith("/ProxyCommand")) {
                return@MockEngine respond(INSTANCES, HttpStatusCode.OK, jspb)
            }
            val command = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val isList = command.contains("/GetAllCascadeTrajectories")
            if (isList && isListFailing.get()) {
                return@MockEngine respond("list failed", HttpStatusCode.InternalServerError)
            }
            val payload = when {
                isList -> """{"trajectorySummaries":{"demo-chat-1":{"summary":"Demo","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
                command.contains("/GetWorkspaceInfos") -> """{"workspaceInfos":[{"workspaceUri":"file:///demo/project"}]}"""
                else -> "{}"
            }
            respond("""["${payload.encodeToByteArray().encodeBase64()}",[]]""", HttpStatusCode.OK, jspb)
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
        const val HOST_ID = "demo-mac-list"
        const val NOTICE = "missing-conversation-list-notice"
        const val RETRY = "btn-missing-conversation-list-retry"
        val HOST_SCOPE = AgentsHostFilterScope.LocalHost(id = HOST_ID, name = "demo-mac")
        const val INSTANCES = """[[["$HOST_ID",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
    }
}
