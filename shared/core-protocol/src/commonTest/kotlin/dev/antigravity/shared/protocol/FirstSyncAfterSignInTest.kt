package dev.antigravity.shared.protocol

import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.CHAT_ID
import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.LIST
import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.STATUS
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Signing in downloads the conversation list too. The first sync joins that download, but never one that is over. */
@OptIn(ExperimentalCoroutinesApi::class)
class FirstSyncAfterSignInTest {

    @Test
    fun aListThatFailsAfterTheSignInIsNotAnsweredWithTheOneFromBefore() = runTest {
        val isListFailing = MutableStateFlow(false)
        val relay = WeakRelayFixture(this) { method, _ ->
            val isFailure = method == LIST && isListFailing.value
            RelayAnswer(firstByteMs = 50L, status = if (isFailure) HttpStatusCode.InternalServerError else HttpStatusCode.OK)
        }
        // On a busy phone nobody has tidied up after the sign-in yet.
        relay.client.managedAsyncScopeOverride = CoroutineScope(SupervisorJob() + ThreadWithoutATurn)
        relay.client.verifyConnection()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, relay.arrivalsOf(LIST).size, "The sign-in must have its list for this check")
        val statusReads = relay.arrivalsOf(STATUS).size

        isListFailing.value = true
        val result = relay.fetchList()

        assertTrue(relay.arrivalsOf(LIST).size > 1, "The computer was not asked")
        assertEquals(emptyList(), result.summaries.map { it.cascadeId })
        assertEquals(statusReads + 1, relay.arrivalsOf(STATUS).size)
    }

    @Test
    fun theFirstSyncJoinsTheListThatIsStillArriving() = runTest {
        val relay = WeakRelayFixture(this) { method, _ -> RelayAnswer(firstByteMs = if (method == LIST) 2_000L else 50L) }
        relay.client.verifyConnection()

        val result = relay.fetchList()

        assertEquals(listOf(CHAT_ID), result.summaries.map { it.cascadeId })
        assertEquals(1, relay.arrivalsOf(LIST).size, "The list was downloaded twice")
    }

    private object ThreadWithoutATurn : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
    }
}
