package dev.antigravity.android.core.platform

import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveQueue
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidLiveQueueStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripAndColdStartAdvanceNextFromDisk() {
        val dir = tempFolder.newFolder("live-queue-store")
        val store = AndroidLiveQueueStore(storageDirectory = dir)
        val nowMs = 1_750_000_000_000L

        assertNull(store.load())

        val initial = LiveQueueState(
            items = listOf(
                LiveQueueItem(
                    cascadeId = "c1",
                    title = "First card",
                    group = LiveQueueGroup.NEEDS_YOU,
                    status = CortexStepStatus.WAITING,
                    updatedAtEpochMs = nowMs - 1_000L,
                    pendingApprovalStepIndex = 4,
                ),
                LiveQueueItem(
                    cascadeId = "c2",
                    title = "Second card",
                    group = LiveQueueGroup.UNREAD,
                    status = CortexStepStatus.DONE,
                    updatedAtEpochMs = nowMs - 2_000L,
                    isUnread = true,
                ),
            ),
            focusCascadeId = "c1",
            lastTapAtEpochMs = null,
            shownAtEpochMs = nowMs,
            updatedAtEpochMs = nowMs,
        )

        assertTrue(store.save(initial))

        // Reload from a fresh store instance pointing at the same directory (simulating cold start)
        val coldStartStore = AndroidLiveQueueStore(storageDirectory = dir)
        val loaded = coldStartStore.load()
        assertEquals(initial, loaded)

        // Advance next directly from disk without network
        val advanced = coldStartStore.advanceNext(nowEpochMs = nowMs + 1_200L)
        assertNotNull(advanced)
        assertEquals("c2", advanced?.focus?.cascadeId)
        assertEquals(nowMs + 1_200L, advanced?.lastTapAtEpochMs)
        assertEquals(nowMs + 1_200L, advanced?.shownAtEpochMs)
        assertEquals(true, advanced?.items?.get(1)?.isUnread)

        // Persisted state reflects the advanced focus
        assertEquals("c2", coldStartStore.load()?.focus?.cascadeId)

        // Clearing removes the file cleanly
        coldStartStore.clear()
        assertNull(coldStartStore.load())
    }
}
