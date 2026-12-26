package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.SwarmBoardPayload
import dev.antigravity.shared.model.SwarmMemberItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwarmBoardLruCacheTest {

    private fun sampleBoard(
        id: String,
        title: String = "Swarm $id",
        status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
    ): SwarmBoardPayload = SwarmBoardPayload(
        swarmId = id,
        title = title,
        members = listOf(
            SwarmMemberItem(
                name = "worker-$id",
                role = "Specialist",
                status = status,
                conversationId = "child-$id",
            )
        ),
        status = status,
        coordinatorConversationId = id,
    )

    @Test
    fun monotonicTtlCacheServesFreshWithoutExtendingTtlAndEvictsLru() = runTest {
        var nowMs = 1_000L
        val cache = SwarmBoardLruCache(
            config = SwarmBoardCacheConfig(maxEntries = 2, activeTtlMs = 8_000L),
            nowMonotonicMs = { nowMs },
        )

        cache.put("c1", sampleBoard("c1"), ttlMs = 8_000L)
        nowMs = 2_000L
        cache.put("c2", sampleBoard("c2"), ttlMs = 8_000L)

        // Touch c1 so c2 becomes least-recently-used; read hit MUST NOT extend c1's TTL.
        nowMs = 6_000L
        assertTrue(cache.lookup("c1") is SwarmBoardLruCache.LookupResult.Fresh)

        // Insert c3 -> evicts c2 (LRU), preserves c1 and c3.
        cache.put("c3", sampleBoard("c3"), ttlMs = 8_000L)
        assertEquals(2, cache.size)
        assertEquals(listOf("c1", "c3"), cache.keysSnapshot())

        // Exact half-open TTL boundary: c1 was inserted at t=1_000 with ttl=8_000 -> stale at t=9_000.
        nowMs = 9_000L
        assertTrue(cache.lookup("c1") is SwarmBoardLruCache.LookupResult.Stale)
    }

    @Test
    fun storeRefreshSwarmBoardCoalescesInFlightHonorsTtlAndSupportsForceRefresh() = runTest {
        var nowMs = 10_000L
        val store = OrchestrationAndSideChannelStore(
            swarmCacheConfig = SwarmBoardCacheConfig(
                maxEntries = 3,
                activeTtlMs = 8_000L,
                settledTtlMs = 60_000L,
                negativeTtlMs = 15_000L,
            ),
            swarmMonotonicClock = { nowMs },
        )

        val gate = CompletableDeferred<Unit>()
        var fetchCount = 0
        val call1 = async {
            store.refreshSwarmBoard(cascadeId = "cas-a", isConversationRunning = true) {
                fetchCount += 1
                gate.await()
                sampleBoard("cas-a", title = "V$fetchCount")
            }
        }
        val call2 = async {
            store.refreshSwarmBoard(cascadeId = "cas-a", isConversationRunning = true) {
                fetchCount += 1
                sampleBoard("cas-a", title = "ShouldBeCoalesced")
            }
        }
        gate.complete(Unit)
        val r1 = call1.await()
        val r2 = call2.await()
        assertEquals(1, fetchCount)
        assertEquals("V1", r1?.title)
        assertEquals("V1", r2?.title)
        assertEquals("cas-a", store.state.value.swarmBoardCascadeId)

        // Within active TTL (8s), subsequent opens hit L1 cache with 0 network calls.
        nowMs += 4_000L
        val cached = store.refreshSwarmBoard(cascadeId = "cas-a", isConversationRunning = true) {
            fetchCount += 1
            sampleBoard("cas-a", title = "ShouldNotFetch")
        }
        assertEquals(1, fetchCount)
        assertEquals("V1", cached?.title)

        // Force refresh bypasses TTL and fetches fresh board.
        val forced = store.refreshSwarmBoard(
            cascadeId = "cas-a",
            isConversationRunning = false,
            forceRefresh = true,
        ) {
            fetchCount += 1
            sampleBoard("cas-a", title = "V2", status = CortexStepStatus.DONE)
        }
        assertEquals(2, fetchCount)
        assertEquals("V2", forced?.title)

        // Settled board uses longer 60s TTL: still fresh after 30s!
        nowMs += 30_000L
        val settledHit = store.refreshSwarmBoard(cascadeId = "cas-a", isConversationRunning = false) {
            fetchCount += 1
            sampleBoard("cas-a", title = "TooSoon")
        }
        assertEquals(2, fetchCount)
        assertEquals("V2", settledHit?.title)

        // Switching to another conversation projects zero stale data from cas-a.
        store.activateSwarmForConversation("cas-b")
        assertNull(store.state.value.swarmBoard)
        assertEquals("cas-b", store.state.value.swarmBoardCascadeId)

        // Switching back to cas-a projects L1 cached board instantly with 0 network calls.
        store.activateSwarmForConversation("cas-a")
        assertNotNull(store.state.value.swarmBoard)
        assertEquals("V2", store.state.value.swarmBoard?.title)

        // Memory pressure critical trims to 1 entry while protecting active cas-a.
        store.refreshSwarmBoard("cas-b", forceRefresh = true) { sampleBoard("cas-b") }
        store.refreshSwarmBoard("cas-c", forceRefresh = true) { sampleBoard("cas-c") }
        assertEquals(3, store.swarmCacheSize())
        store.trimSwarmCache(protectedCascadeIds = setOf("cas-a"), pressureLevel = MemoryPressureLevel.CRITICAL)
        assertEquals(1, store.swarmCacheSize())

        // Clear purges all cached boards (e.g., on disconnect/account switch).
        store.clearSwarmCache()
        assertEquals(0, store.swarmCacheSize())
        assertNull(store.state.value.swarmBoard)
        assertFalse(store.state.value.isLoadingSwarmBoard)
    }

    @Test
    fun whyASwarmDidNotComeStaysUntilTheNextAnswer() = runTest {
        val store = OrchestrationAndSideChannelStore()
        store.refreshSwarmBoard("cas-a") { error("no answer") }
        val reason = assertNotNull(store.state.value.swarmBoardFailure)

        store.refreshSwarmBoard("cas-a", forceRefresh = true) {
            assertEquals(reason, store.state.value.swarmBoardFailure, "Retry shows a ring in its place")
            assertTrue(store.state.value.isLoadingSwarmBoard)
            sampleBoard("cas-a")
        }
        assertNull(store.state.value.swarmBoardFailure)

        store.refreshSwarmBoard("cas-a", forceRefresh = true) { error("no answer") }
        store.refreshSwarmBoard("cas-b") {
            assertNull(store.state.value.swarmBoardFailure, "It was about another conversation")
            sampleBoard("cas-b")
        }
    }
}
