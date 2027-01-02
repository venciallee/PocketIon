package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

internal const val DEMO_MAC = "uuid-online"

private val HEADERS = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
private const val SIDECARS =
    """{"sidecars":[{"sidecarId":"auto-new","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule",""" +
        """"displayName":"Nightly changelog","args":["CRON_TZ=UTC 0 2 * * *","agentapi","new-conversation","--","Check"]},""" +
        """"userConfig":{"enabled":true}}]}"""

/**
 * A computer behind the relay, without real data.
 *
 * @param otherComputer the id of a second one that is online, too, and answers the same
 */
internal class DemoMac(otherComputer: String? = null) {
    private val roster = listOfNotNull(DEMO_MAC, otherComputer)
        .joinToString(",", prefix = "[[", postfix = "],5]") { """["$it",["demo-mac","2.42.0",1],1,[1794406100,0]]""" }

    /** The name of a request it answers with an error. */
    var beforeListAnswer: (() -> Unit)? = null
    val refuses = MutableStateFlow<String?>(null)
    private val requests = MutableStateFlow(emptyList<String>())
    val stepReads: Int get() = requests.value.count { "/GetCascadeTrajectorySteps" in it }
    val listsSent: Int get() = requests.value.count { "/GetSidecars" in it }
    val artifactReads: Int
        get() = requests.value.count {
            "/GetArtifactSnapshots" in it || "/GetTrajectoryFileDiffs" in it || "/GetTurnDiff" in it
        }

    /** What was sent to do something with an automation: on, off, run now, delete. */
    val automationActions: List<String> get() = requests.value.filter { "/ManageSidecar" in it }

    val engine = MockEngine { request ->
        val body = when (val content = request.body) {
            is ByteArrayContent -> content.bytes().decodeToString()
            is TextContent -> content.text
            else -> ""
        }
        if ("/GetSidecars" in body) beforeListAnswer?.invoke()
        requests.update { it + body }
        when {
            request.url.encodedPath.endsWith("/ListInstances") ->
                respond(roster, HttpStatusCode.OK, HEADERS)
            refuses.value?.let { "/$it" in body } == true -> respond("server error", HttpStatusCode.InternalServerError)
            "/GetSidecars" in body -> respond(proxied(SIDECARS), HttpStatusCode.OK, HEADERS)
            else -> respond(proxied("{}"), HttpStatusCode.OK, HEADERS)
        }
    }

    /** The start of a session goes on in the background. Until then a count says nothing. */
    suspend fun untilNobodyAsks() = withTimeout(5_000L) {
        do {
            val before = requests.value.size
            delay(300L)
        } while (requests.value.size != before)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun proxied(json: String): String =
        """["${Base64.encode(json.encodeToByteArray())}",[["content-type","application/json"]]]"""
}

/** A phone that is paired with [mac] and connected. */
internal suspend fun coordinatorFor(mac: DemoMac): AntigravityCoreCoordinator {
    val secrets = InMemorySecretStore()
    secrets.saveCredentials(
        SavedBackendCredentials(
            endpointUrlString = "https://antigravity.google.com/r/$DEMO_MAC",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            hostname = "demo-mac",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            authUser = "0",
            resolvedInstanceUuid = DEMO_MAC,
            relayApiKey = "AI" + "zaSyTESTNAMEDAUTOMATIONS00000000000000",
        ),
    )
    val coordinator = AntigravityCoreCoordinator(
        secretStore = secrets,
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
                httpClientOverride = HttpClient(mac.engine),
            )
        },
    )
    coordinator.actionFeedbackAutoDismissEnabled = false
    coordinator.restoreSavedSession(startSummaryStream = false)
    mac.untilNobodyAsks()
    coordinator.connectionStore.activeClient()?.setReadMicroCacheEnabledForTesting(false)
    assertTrue(coordinator.connectionStore.state.value.isConnected)
    return coordinator
}
