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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        assertFalse(withContext(Dispatchers.Default) { app.openPairingLink(noUse) })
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

    @Test
    fun retryTriesTheLinkAgainAndSaysItWhenThatFailsToo() = runTest {
        val app = pairedApp()
        app.actionFeedbackAutoDismissEnabled = false
        val asked = Channel<Unit>(Channel.UNLIMITED)
        app.sayPairingLinkFailed(IllegalStateException("made-up")) {
            asked.send(Unit)
            error("made-up")
        }
        val first = assertNotNull(app.currentActionFeedback.value)
        assertNotNull(first.action, "it can be tried again")
        app.invokeCurrentActionFeedbackAction()
        val second = withContext(Dispatchers.Default) {
            withTimeout(10_000) {
                asked.receive()
                app.currentActionFeedback.first { it != null && it.id != first.id }
            }
        }
        assertEquals(first.textEn, second?.textEn)
        assertNotNull(second?.action)
        app.close()
    }

    @Test
    fun aConnectionThatWasStoppedByHandIsNoFailure() = runTest {
        val app = pairedApp()
        app.sayPairingLinkFailed(CancellationException("stopped")) {}
        assertNull(app.currentActionFeedback.value)
        app.close()
    }

    // ---------------------------------------------------------------- a link from another app or a web page

    private val elsewhere = "pocketion://pair?url=https://192.0.2.7:8443&csrf=other&name=demo-mac"

    @Test
    fun aLinkFromOutsideAsksAndSendsNothingBeforeTheYes() = runTest {
        val app = pairedApp()
        val before = app.connectionState.value
        asked.clear()
        app.receivePairingLink(elsewhere)
        assertEquals("192.0.2.7:8443", app.pairingLinkQuestion.value?.address)
        assertEquals(before, app.connectionState.value)
        assertEquals(emptyList(), asked.filter { "192.0.2.7" in it })

        app.forgetAskedLink()
        assertNull(app.pairingLinkQuestion.value)
        assertEquals(before, app.connectionState.value)
        assertEquals("https://127.0.0.1:42100", secrets.loadCredentials()?.endpointUrlString)
        app.connectAskedLink()
        assertEquals(emptyList(), asked.filter { "192.0.2.7" in it }, "after the no there is nothing to connect")
        app.close()
    }

    @Test
    fun afterTheYesItConnectsToTheAddressThatWasShown() = runTest {
        val app = pairedApp()
        app.receivePairingLink(elsewhere)
        app.connectAskedLink()
        withContext(Dispatchers.Default) {
            withTimeout(10_000) { app.connectionState.first { it.isConnected && it.activeHost?.endpointUrl == "https://192.0.2.7:8443" } }
        }
        assertNull(app.pairingLinkQuestion.value)
        assertEquals("https://192.0.2.7:8443", secrets.loadCredentials()?.endpointUrlString)
        app.close()
    }

    @Test
    fun whenItDoesNotAnswerTheComputerBeforeStaysConnected() = runTest {
        dead = "192.0.2.7"
        val app = pairedApp()
        app.actionFeedbackAutoDismissEnabled = false
        val before = app.connectionState.value
        app.receivePairingLink(elsewhere)
        app.connectAskedLink()
        val said = withContext(Dispatchers.Default) {
            withTimeout(30_000) { app.currentActionFeedback.first { it?.tone == ActionFeedbackTone.ERROR } }
        }
        assertNotNull(said?.action, "it can be tried again")
        assertEquals("192.0.2.7:8443 didn’t answer.", said.textEn)
        val after = app.connectionState.value
        assertTrue(after.isConnected)
        assertFalse(after.isConnecting)
        assertEquals(before.activeHost, after.activeHost)
        assertEquals(before.knownHosts, after.knownHosts)
        assertNull(after.errorText)
        assertEquals("https://127.0.0.1:42100", secrets.loadCredentials()?.endpointUrlString)
        app.close()
    }

    @Test
    fun aLinkThatHidesItsAddressIsRefusedWithoutAQuestion() = runTest {
        val app = pairedApp()
        app.actionFeedbackAutoDismissEnabled = false
        val before = app.connectionState.value
        app.receivePairingLink("pocketion://pair?url=https://127.0.0.1@192.0.2.7&csrf=x")
        assertNull(app.pairingLinkQuestion.value)
        assertEquals(PairingScan.Notice.FOREIGN_CODE.text(AppLanguage.ENGLISH), app.currentActionFeedback.value?.textEn)
        assertEquals(before, app.connectionState.value)
        app.close()
    }

    private val secrets = InMemorySecretStore()
    private val asked = mutableListOf<String>()
    private var dead: String? = null

    private suspend fun pairedApp(): AntigravityCoreCoordinator {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            asked += request.url.toString()
            if (request.url.host == dead) error("Connection refused")
            if (request.url.encodedPath.endsWith("/StreamAgentStateUpdates")) awaitCancellation()
            respond("{}", HttpStatusCode.OK, json)
        }
        return AntigravityCoreCoordinator(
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
