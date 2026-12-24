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
import io.ktor.http.headersOf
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

/** A stand-in computer behind the relay. It answers everything until [failsWith] is set. */
internal class AutomationLiveHost {
    @Volatile var failsWith: HttpStatusCode? = null

    /** Holds every answer back until it is completed. */
    @Volatile var gate: CompletableDeferred<Unit>? = null
    val calls = java.util.concurrent.CopyOnWriteArrayList<String>()

    private val engine = MockEngine { request ->
        val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val path = request.url.encodedPath
        when {
            path.endsWith("/ListInstances") -> respond(
                """[[["$HOST_UUID",["demo-mac-studio","2.38.0",true],1,[1740000000,0]]],5]""",
                HttpStatusCode.OK,
                headers,
            )
            path.endsWith("/ProxyCommand") -> {
                calls += request.url.parameters["\$unique"].orEmpty()
                gate?.await()
                val failure = failsWith
                if (failure != null) {
                    respond("refused", failure, headers)
                } else {
                    respond("""["e30=",[["content-type","application/json"]]]""", HttpStatusCode.OK, headers)
                }
            }
            else -> respond("", HttpStatusCode.NotFound)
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
    }
}

private object SignedOutCookies : LiveCookieProvider {
    override suspend fun readCookieHeader(targetOrigin: String): String? = "SAPISID=test; SID=test"
    override suspend fun applySetCookieHeaders(originUrl: String, setCookieHeaders: List<String>) = Unit
    override suspend fun renewSessionSilently(originUrl: String, reason: String): SilentCookieRenewalResult? =
        SilentCookieRenewalResult(requiresInteractiveSignIn = true, failureReason = "expired")
    override suspend fun clearCookies() = Unit
}
