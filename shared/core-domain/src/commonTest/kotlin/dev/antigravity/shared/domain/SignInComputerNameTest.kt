package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.RelayInstanceInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

/** Whose name the sign-in page and Welcome say. The Swift twin is `SignInComputerNameTests.swift`. */
class SignInComputerNameTest {
    private fun computer(id: String, name: String) =
        RemoteHostInstance(instanceId = id, hostname = name, endpointUrl = "$RELAY/r/$id")

    private val open = ConnectionState(hasPairedBackend = true, activeHost = computer(FIRST, "MacBook Pro"))
    private val officeIMac = RelayInstanceInfo(uuid = SECOND, name = "Office iMac")

    @Test
    fun theOpenComputerHasItsName() {
        assertEquals("MacBook Pro", open.signInComputerName("$RELAY/r/$FIRST"))
    }

    @Test
    fun aSignInWithoutAComputerIsForTheOpenOne() {
        assertEquals("MacBook Pro", open.signInComputerName(RELAY))
        assertEquals("MacBook Pro", open.signInComputerName(""))
        assertNull(ConnectionState().signInComputerName(RELAY))
    }

    @Test
    fun whatAnAttemptBeforeLeftBehindIsNoOpenComputer() {
        val leftBehind = open.copy(hasPairedBackend = false)
        assertNull(leftBehind.signInComputerName(RELAY))
        assertNull(leftBehind.signInComputerName(""))
    }

    @Test
    fun aShortLinkCanLeadToAnyComputer() {
        listOf("https://g.co/desk", "g.co/desk", "https://c.gle/desk", "https://goo.gl/desk", "https://desk.page.link/a")
            .forEach { assertNull(open.signInComputerName(it), it) }
    }

    @Test
    fun anotherKnownComputerHasItsOwnName() {
        val url = "$RELAY/r/$SECOND"
        assertEquals("Office iMac", open.copy(availableRelayInstances = listOf(officeIMac)).signInComputerName(url))
        assertEquals("Office iMac", open.copy(knownHosts = listOf(computer(SECOND, "Office iMac"))).signInComputerName(url))
    }

    @Test
    fun anUnknownComputerNeverHasTheNameOfTheOpenOne() {
        assertNull(open.signInComputerName("$RELAY/r/$SECOND"))
    }

    /** What stands in for a name while it connects gives way to the name another list has. */
    @Test
    fun aPlaceholderIsNoName() {
        val connecting = open.copy(activeHost = computer(SECOND, "Antigravity Desktop"))
        assertNull(connecting.signInComputerName("$RELAY/r/$SECOND"))
        val listed = connecting.copy(availableRelayInstances = listOf(officeIMac))
        assertEquals("Office iMac", listed.signInComputerName("$RELAY/r/$SECOND"))
    }

    // While it connects

    /** A computer was tried and given up, so Welcome is back and `activeHost` is still that one. */
    private fun storeAfterAnAttempt(engine: MockEngine) = ConnectionDomainStore(
        secretStore = InMemorySecretStore(),
        networkMonitor = NoopNetworkReachabilityMonitor(),
        powerStateProvider = StaticPowerStateProvider(),
        preferencesStore = InMemoryPreferencesStore(),
        projectionStorage = InMemoryProjectionStorage(),
        clientFactory = { host, csrf, cookie, authUser, uuid, apiKey, tls ->
            AntigravityKmpRpcClient(
                host = host,
                csrfToken = csrf,
                sessionCookie = cookie,
                authUser = authUser,
                resolvedInstanceUuid = uuid,
                relayApiKey = apiKey,
                tlsConfig = tls,
                httpClientOverride = HttpClient(engine),
            )
        },
    ).apply {
        beginOptimisticConnectingSession("MacBook Pro", RemoteConnectionChannel.CLOUD_RELAY, "$RELAY/r/$FIRST", FIRST)
        assertEquals("MacBook Pro", state.value.connectingComputerName)
        cancelPendingConnectionAttempt()
        assertEquals("MacBook Pro", state.value.activeHost?.hostname, "left behind")
    }

    /** The name before the relay has told which computers there are, and the one after. */
    private suspend fun namesWhileConnecting(link: String): Pair<String?, String?> = withContext(Dispatchers.Default) {
        lateinit var store: ConnectionDomainStore
        val before = CompletableDeferred<String?>()
        val after = CompletableDeferred<String?>()
        val json = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        store = storeAfterAnAttempt(
            MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        before.complete(store.state.value.connectingComputerName)
                        respond("""[[["$SECOND",["Office iMac","2.38.0",true],1,[1740000000,0]]],5]""", HttpStatusCode.OK, json)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        after.complete(store.state.value.connectingComputerName)
                        respond("""["e30=",[["content-type","application/json"]]]""", HttpStatusCode.OK, json)
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            },
        )
        store.connectCloudRelay(
            relayUrlString = link,
            sessionCookie = "SAPISID=made_up; SID=made_up",
            relayApiKey = "AI" + "zaSyCONNECTINGNAMETEST0000000000000000",
        )
        before.await() to after.await()
    }

    @Test
    fun whileItConnectsItNamesTheScannedComputerAndNotTheOneBefore() = runTest {
        assertEquals(null to "Office iMac", namesWhileConnecting("$RELAY/r/$SECOND"))
    }

    @Test
    fun aLinkWithoutAComputerGetsItsNameFromTheRelay() = runTest {
        assertEquals(null to "Office iMac", namesWhileConnecting(RELAY))
    }

    @Test
    fun aDirectConnectionHasTheNameFromItsCode() = runTest {
        val seen = CompletableDeferred<String?>()
        lateinit var store: ConnectionDomainStore
        store = storeAfterAnAttempt(
            MockEngine {
                seen.complete(store.state.value.connectingComputerName)
                respond("", HttpStatusCode.NotFound)
            },
        )
        // Nobody answers at this address, so the attempt fails. The name is looked at while it runs.
        withContext(Dispatchers.Default) {
            runCatching { store.connectWithPairingUri("pocketion://pair?url=https://192.0.2.7:8443&csrf=made-up&name=Studio%20Mac") }
        }
        assertEquals("Studio Mac", seen.await())
    }

    private companion object {
        const val RELAY = "https://antigravity.google.com"
        const val FIRST = "0a0a0a0a-1a1a-2b2b-3c3c-4d4d4d4d4d4d"
        const val SECOND = "0f0f0f0f-1a1a-2b2b-3c3c-4d4d4d4d4d4d"
    }
}
