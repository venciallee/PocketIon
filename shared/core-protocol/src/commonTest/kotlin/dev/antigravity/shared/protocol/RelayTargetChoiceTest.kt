package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** Calls that name no host go to the current target. Only the user's choice, or an operation for that choice, moves it. */
class RelayTargetChoiceTest {

    private val first = "host-first"
    private val second = "host-second"

    private class Relay(val gate: CompletableDeferred<Unit>? = null) {
        val asked = CompletableDeferred<Unit>()
        val engine = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/ListInstances")) {
                asked.complete(Unit)
                gate?.await()
                respond(
                    """[[["host-first",["Desk-A","2.35.0",true],1,[1740000000,0]],["host-second",["Desk-B","2.35.0",true],1,[1740000000,0]]],5]""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            } else {
                respond("", HttpStatusCode.NotFound)
            }
        }
    }

    private fun clientFor(relay: Relay) = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = first,
            hostname = "Desk-A",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$first",
        ),
        sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
        relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
        httpClientOverride = HttpClient(relay.engine),
    )

    /** The client races its requests against its own deadlines, which a virtual clock would end at once. */
    private fun onRealClock(block: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, block) }

    @Test
    fun answerThatArrivesAfterAnotherHostWasChosenDoesNotUndoTheChoice() = onRealClock {
        val gate = CompletableDeferred<Unit>()
        val relay = Relay(gate)
        val client = clientFor(relay)
        client.setTargetRelayInstance(first, "Desk-A")

        val lateAnswer = async { client.resolveCloudRelayInstance(preferredIdentifier = first, allowCrossHostFallback = false) }
        relay.asked.await()
        client.setTargetRelayInstance(second, "Desk-B")
        gate.complete(Unit)

        assertEquals(first, lateAnswer.await().selected.uuid)
        assertEquals(second, client.currentResolvedInstanceUuid())
    }

    @Test
    fun askingAboutAnotherHostKeepsTheTarget() = onRealClock {
        val client = clientFor(Relay())
        client.resolveCloudRelayInstance(preferredIdentifier = second, allowCrossHostFallback = false)

        client.probeHostReachability(allowCrossHostFallback = false, preferredTargetUuid = first, keepsCurrentTarget = true)

        assertEquals(second, client.currentResolvedInstanceUuid())
    }

    @Test
    fun connectingToAHostMakesItTheTarget() = onRealClock {
        val client = clientFor(Relay())
        client.setTargetRelayInstance(second, "Desk-B")

        client.resolveCloudRelayInstance(preferredIdentifier = first, allowCrossHostFallback = false)

        assertEquals(first, client.currentResolvedInstanceUuid())
    }
}
