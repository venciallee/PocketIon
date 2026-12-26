package dev.antigravity.shared.protocol

import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.CHAT_ID
import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.HOST_ID
import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.LIST
import dev.antigravity.shared.protocol.WeakRelayFixture.Companion.STATUS
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a person on a slow link must still get: the conversation list, without waiting for the rest. */
class WeakNetworkListSyncTest {

    @Test
    fun aListThatIsStillArrivingIsNotCutOff() = runTest {
        val relay = WeakRelayFixture(this) { method, _ ->
            if (method == LIST) RelayAnswer(firstByteMs = 2_000L, chunks = 40, chunkGapMs = 1_000L) else RelayAnswer(1_400L)
        }

        val result = relay.fetchList()

        assertEquals(listOf(CHAT_ID), result.summaries.map { it.cascadeId })
        assertEquals(1, relay.arrivalsOf(LIST).size, "The list was thrown away and downloaded again from the start")
    }

    @Test
    fun aListTheHostNeedsLongToPrepareIsNotAskedForTwice() = runTest {
        val relay = WeakRelayFixture(this) { method, _ -> RelayAnswer(if (method == LIST) 18_000L else 1_400L) }

        val result = relay.fetchList()

        assertEquals(listOf(CHAT_ID), result.summaries.map { it.cascadeId })
        assertEquals(1, relay.arrivalsOf(LIST).size)
    }

    @Test
    fun aListThatStopsArrivingIsGivenUpAndAskedForOnceMore() = runTest {
        val relay = WeakRelayFixture(this) { method, sequence ->
            if (method == LIST && sequence == 0) {
                RelayAnswer(firstByteMs = 2_000L, chunks = 10, chunkGapMs = 1_000L, stallAfterChunks = 3)
            } else {
                RelayAnswer(1_400L)
            }
        }

        val result = relay.fetchList()

        assertEquals(listOf(CHAT_ID), result.summaries.map { it.cascadeId })
        val (first, second) = relay.arrivalsOf(LIST).also { assertEquals(2, it.size) }
        assertEquals(24_000L, second.atMs - first.atMs, "Four seconds of data, then twenty of silence")
    }

    @Test
    fun aListThatNeverFinishesEndsWithinTheTotalLimit() = runTest {
        val relay = WeakRelayFixture(this) { method, _ ->
            if (method == LIST) RelayAnswer(1_000L, chunks = 500, chunkGapMs = 1_000L) else RelayAnswer(1_400L)
        }

        val result = relay.fetchList()

        assertTrue(result.summaries.isEmpty())
        assertEquals(1, relay.arrivalsOf(LIST).size)
        assertTrue(testScheduler.currentTime <= 62_000L, "Took ${testScheduler.currentTime} ms")
    }

    @Test
    fun aDeadConnectionIsReplacedWithoutWaitingOutTheSilenceLimit() = runTest {
        val relay = WeakRelayFixture(this) { _, sequence -> RelayAnswer(if (sequence == 0) 600_000L else 500L) }

        val result = relay.fetchList()

        assertEquals(listOf(CHAT_ID), result.summaries.map { it.cascadeId })
        assertTrue(testScheduler.currentTime <= 10_000L, "Took ${testScheduler.currentTime} ms")
    }

    @Test
    fun aSlowLinkIsNotTakenForADeadOneTwice() = runTest {
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = 12_000L) }

        val list = relay.client.getAllCascadeTrajectories(instanceUuidOverride = HOST_ID)

        assertEquals(listOf(CHAT_ID), list.map { it.cascadeId })
        assertEquals(2, relay.arrivalsOf(LIST).size)
    }

    @Test
    fun aListWhoseHeadersHaveArrivedIsNotAskedForTwice() = runTest {
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = 500L, bodyDelayMs = 12_000L) }

        val list = relay.client.getAllCascadeTrajectories(instanceUuidOverride = HOST_ID)

        assertEquals(listOf(CHAT_ID), list.map { it.cascadeId })
        assertEquals(1, relay.arrivalsOf(LIST).size, "The connection had answered, so only the computer was slow")
    }

    @Test
    fun aHostThatAnswersNothingIsReportedAsQuicklyAsBefore() = runTest {
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = 600_000L) }

        val result = runCatching { relay.fetchList() }.getOrNull()

        assertTrue(result?.summaries.isNullOrEmpty())
        assertTrue(testScheduler.currentTime <= 17_000L, "Took ${testScheduler.currentTime} ms")
    }

    @Test
    fun theListIsSentAtOnceWhileOtherReadsAreSlow() = runTest {
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = 1_500L) }
        val others = readFolders(relay, count = 6)
        advanceTimeBy(100L)
        val askedAtMs = testScheduler.currentTime

        val list = async { relay.client.getAllCascadeTrajectories(instanceUuidOverride = HOST_ID) }
        advanceTimeBy(200L)
        runCurrent()

        val waitedMs = relay.arrivalsOf(LIST).firstOrNull()?.let { it.atMs - askedAtMs }
        assertTrue(waitedMs != null && waitedMs <= 200L, "The list waited in line behind other reads (waited=$waitedMs)")
        list.await()
        others.awaitAll()
    }

    @Test
    fun answersAtTheirUsualPaceNeverForceReadsIntoSingleFile() = runTest {
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = 1_500L) }
        readFolders(relay, count = 8).awaitAll()
        val askedAtMs = testScheduler.currentTime

        val list = async { relay.client.getAllCascadeTrajectories(instanceUuidOverride = HOST_ID) }
        val status = async { relay.client.getWorkspaceInfos(instanceUuidOverride = HOST_ID) }
        val folder = readFolders(relay, count = 1)
        advanceTimeBy(200L)
        runCurrent()

        val sent = relay.arrivals.filter { it.atMs >= askedAtMs }.map { it.method }.toSet()
        assertEquals(setOf(LIST, STATUS, FOLDER), sent, "Our own waiting line was mistaken for a bad network")
        list.await()
        status.await()
        folder.awaitAll()
    }

    @Test
    fun readsRunSideBySideAgainWithinSecondsOfTheLinkRecovering() = runTest {
        var linkDelayMs = 4_000L
        val relay = WeakRelayFixture(this) { _, _ -> RelayAnswer(firstByteMs = linkDelayMs) }
        readFolders(relay, count = 6).awaitAll()

        linkDelayMs = 200L
        repeat(8) {
            readFolders(relay, count = 1).awaitAll()
            advanceTimeBy(1_000L)
        }
        linkDelayMs = 2_000L
        val burst = readFolders(relay, count = 6)
        advanceTimeBy(100L)
        runCurrent()

        assertTrue(relay.activeOnWire >= 4, "Ten seconds after recovery only ${relay.activeOnWire} reads run at once")
        burst.awaitAll()
    }

    @Test
    fun noDiagnosticProbeCompetesWithAReadStillOnTheWire() = runTest {
        val relay = WeakRelayFixture(this) { method, _ ->
            if (method == LIST) RelayAnswer(firstByteMs = 1_000L, chunks = 6, chunkGapMs = 1_000L) else RelayAnswer(5_000L)
        }
        val list = launch { relay.client.getAllCascadeTrajectories(instanceUuidOverride = HOST_ID) }
        runCatching {
            relay.client.callUnaryJson(method = FOLDER, instanceUuidOverride = HOST_ID, perCallTimeoutMs = 1_000L)
        }
        advanceTimeBy(1_000L)
        runCurrent()

        assertTrue(list.isActive, "The list must still be arriving for this check to mean anything")
        assertEquals(0, relay.arrivalsOf(STATUS).size, "A diagnostic probe was sent into a busy link")
        list.join()
    }

    private fun TestScope.readFolders(relay: WeakRelayFixture, count: Int) = List(count) { index ->
        async {
            relay.client.callUnaryJson(
                method = FOLDER,
                body = buildJsonObject { put("path", "/demo/${testScheduler.currentTime}/$index") },
                instanceUuidOverride = HOST_ID,
            )
        }
    }

    private companion object {
        const val FOLDER = "ReadDir"
    }
}
