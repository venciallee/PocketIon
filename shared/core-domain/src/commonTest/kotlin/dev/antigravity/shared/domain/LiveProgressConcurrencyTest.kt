package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The live notification is refreshed from the main thread and from a background poller at the same time. */
class LiveProgressConcurrencyTest {
    private fun summaries(round: Int) = (0 until 40).map { index ->
        CascadeSummary(
            cascadeId = "demo-live-$index",
            title = "Task $index",
            projectSlug = "demo",
            workspaceUri = "file:///Users/dev/demo",
            status = if ((index + round) % 2 == 0) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
            stepCount = 3,
        )
    }

    @Test
    fun `simultaneous refreshes never fail`() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
            coroutineScope {
                launch {
                    repeat(400) { round -> coordinator.conversationSyncStore.updateSummaries { summaries(round) } }
                }
                repeat(4) {
                    launch {
                        repeat(400) { round ->
                            if (round % 50 == 0) coordinator.markLiveTasksAcknowledged()
                            assertNotNull(coordinator.liveProgressSnapshot())
                        }
                    }
                }
            }
            coordinator.conversationSyncStore.updateSummaries { summaries(round = 0) }
            assertEquals(20, coordinator.liveProgressSnapshot()?.runningTaskCount)
        }
    }
}
