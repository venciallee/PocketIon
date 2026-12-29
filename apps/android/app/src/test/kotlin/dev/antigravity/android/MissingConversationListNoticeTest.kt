package dev.antigravity.android

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.domain.PulledList
import dev.antigravity.shared.model.AgentsHostFilterScope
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

/** The desktop is online and sends its projects, while its conversation list fails and later recovers via pull-to-refresh. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MissingConversationListNoticeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val isListFailing = AtomicBoolean(true)

    @Test
    fun homeStaysQuietWhenListFailsAndRecoversOnPullToRefresh() {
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
            composeRule.waitForIdle()
            assertTrue(
                "Home must not show a redundant red missing-conversation-list banner",
                composeRule.onAllNodesWithText("Couldn't load conversations", substring = true)
                    .fetchSemanticsNodes()
                    .isEmpty(),
            )
            assertTrue(
                "Shared core still tracks the failed list for background recovery",
                "host:$HOST_ID" in coordinator.syncState.value.failedListStartedAtByHostKey,
            )

            isListFailing.set(false)
            runBlocking { coordinator.refreshFromPull(PulledList.HOME) }
            composeRule.waitForIdle()

            assertTrue(
                "Pull-to-refresh must clear the missing list state once the list arrives",
                coordinator.syncState.value.failedListStartedAtByHostKey.isEmpty(),
            )
            assertEquals(listOf("demo-chat-1"), coordinator.syncState.value.summaries.map { it.cascadeId })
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
        val HOST_SCOPE = AgentsHostFilterScope.LocalHost(id = HOST_ID, name = "demo-mac")
        const val INSTANCES = """[[["$HOST_ID",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
    }
}
