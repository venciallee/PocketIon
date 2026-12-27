package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.PairingScan
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectionErrorWords
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A pairing link from another app. No page of ours asked for it, so its failure has to be said by the app itself. */
class OpenedPairingLinkTest {
    /** No request goes out for it: the address in it can't be a computer. */
    private val noUse = "pocketion://pair?url=ftp://192.0.2.7&csrf=made-up"

    @Test
    fun besideAPairedComputerAToastSaysWhatThePairingPageWouldSay() = runTest {
        val app = pairedApp()
        app.actionFeedbackAutoDismissEnabled = false
        withContext(Dispatchers.Default) { app.openPairingLink(noUse) }
        assertTrue(app.connectionState.value.hasPairedBackend, "the computer stays paired")
        val said = assertNotNull(app.currentActionFeedback.value)
        assertEquals(ActionFeedbackTone.ERROR, said.tone)
        assertEquals(PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ENGLISH), said.textEn)
        assertEquals(PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ZH_HANS), said.textZh)
        assertNull(said.action, "the same link again changes nothing")
        app.close()
    }

    @Test
    fun withoutAComputerThePairingPageItselfSaysIt() = runTest {
        val app = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            projectionStorage = InMemoryProjectionStorage(),
            enableForegroundHeartbeatLoop = false,
        )
        withContext(Dispatchers.Default) { app.openPairingLink(noUse) }
        val connection = app.connectionState.value
        assertEquals(
            PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ENGLISH),
            ConnectionErrorWords.pairing(connection.errorText, null, connection.isDeviceNetworkReachable, AppLanguage.ENGLISH),
        )
        assertNull(app.currentActionFeedback.value, "said once, not twice")
        app.close()
    }

    private suspend fun pairedApp(): AntigravityCoreCoordinator {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) awaitCancellation()
            respond("{}", HttpStatusCode.OK, json)
        }
        return AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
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
        ).also {
            it.connectDirectLan(
                endpointUrlString = "https://127.0.0.1:42100",
                csrfToken = "made-up",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
        }
    }
}
