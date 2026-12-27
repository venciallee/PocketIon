package dev.antigravity.android.ui.automations

import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.LiveCookieProvider
import dev.antigravity.shared.platform.SilentCookieRenewalResult
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.SapisidHashGenerator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking

internal const val NIGHTLY = "auto-nightly-audit"

internal fun nightly(): AutomationItem = AntigravityCoreCoordinator.createEsddVerificationCoordinator().automation(NIGHTLY)

internal fun AntigravityCoreCoordinator.automation(id: String): AutomationItem =
    workspaceStore.state.value.automations.first { it.id == id }

internal fun AntigravityCoreCoordinator.showAutomations(automations: List<AutomationItem>) =
    workspaceStore.seedFixture(
        projects = workspaceStore.state.value.projects,
        automations = automations,
        availableRepos = emptyList(),
        contextCandidates = emptyList(),
    )

/** A stand-in computer behind the relay. It answers everything until [failsWith] is set, except [refusedActions]. */
internal class AutomationLiveHost(name: String = "demo-mac-studio") {
    @Volatile var failsWith: HttpStatusCode? = null

    /** The `ManageSidecar` actions it refuses. */
    @Volatile var refusedActions: Set<String> = emptySet()

    /** The methods it has an error for, whatever [failsWith] says. */
    val failingMethods = java.util.concurrent.ConcurrentHashMap<String, HttpStatusCode>()

    /** What it answers when the app reads its automations. */
    @Volatile var sidecars: String = "{}"

    /** What it answers to any other method. */
    val answers = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** What Google answers past the relay, by method. */
    val cloudAnswers = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** Holds every answer back until it is completed. */
    @Volatile var gate: CompletableDeferred<Unit>? = null
    val calls = java.util.concurrent.CopyOnWriteArrayList<String>()

    private val engine = MockEngine { request ->
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val path = request.url.encodedPath
        when {
            path.endsWith("/ListInstances") -> respond(
                """[[["$HOST_UUID",["$name","2.38.0",true],1,[1740000000,0]]],5]""",
                HttpStatusCode.OK,
                headers,
            )
            path.endsWith("/ProxyCommand") -> {
                val method = request.url.parameters["\$unique"].orEmpty()
                calls += method
                gate?.await()
                val body = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                val sent = BASE64_PART.findAll(body).joinToString(" ") { part ->
                    runCatching { String(Base64.getDecoder().decode(part.groupValues[1])) }.getOrDefault("")
                }
                val failure = failingMethods[method] ?: failsWith ?: HttpStatusCode.InternalServerError.takeIf { refusedActions.any(sent::contains) }
                if (failure != null) {
                    respond("refused", failure, headers)
                } else {
                    val answer = if (method == "GetSidecars") sidecars else answers[method] ?: "{}"
                    val encoded = Base64.getEncoder().encodeToString(answer.toByteArray())
                    respond("""["$encoded",[["content-type","application/json"]]]""", HttpStatusCode.OK, headers)
                }
            }
            path.substringAfterLast('/') in cloudAnswers.keys -> {
                val method = path.substringAfterLast('/')
                calls += method
                gate?.await()
                respond(cloudAnswers.getValue(method), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
            }
            // The way past the relay has nothing. A Google sign-in that ran out is refused there, too.
            else -> respond("", failsWith?.takeIf { it == HttpStatusCode.Unauthorized } ?: HttpStatusCode.NotFound)
        }
    }

    val coordinator = AntigravityCoreCoordinator(
        secretStore = InMemorySecretStore(),
        preferencesStore = InMemoryPreferencesStore(),
        projectionStorage = InMemoryProjectionStorage(),
        liveCookieProvider = SignedOutCookies,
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

    init {
        runBlocking {
            coordinator.connectCloudRelay(
                relayUrlString = "${SapisidHashGenerator.DEFAULT_ORIGIN}/r/$HOST_UUID",
                sessionCookie = "SAPISID=test; SID=test",
                authUser = "0",
                resolvedInstanceUuid = HOST_UUID,
                relayApiKey = "AI" + "zaSyEDITSAVETEST00000000000000000000",
                startSummaryStream = false,
            )
        }
        coordinator.showAutomations(listOf(nightly()))
        coordinator.isVerificationMode = false
    }

    fun close() = runBlocking { coordinator.close() }

    companion object {
        const val HOST_UUID = "inst-demo-mac-1"
        private val BASE64_PART = Regex("\"([A-Za-z0-9+/=]{8,})\"")
    }
}

private object SignedOutCookies : LiveCookieProvider {
    override suspend fun readCookieHeader(targetOrigin: String): String? = "SAPISID=test; SID=test"
    override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) = Unit
    override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult? =
        SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
    override suspend fun clearCookies() = Unit
}
