package dev.antigravity.shared.domain

import dev.antigravity.shared.model.BackgroundTaskItem
import dev.antigravity.shared.model.ConversationOverviewSnapshot
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What was shown at once is taken back when the request behind it is called off. */
class CancelledWriteTest {
    @Test
    fun aTaskIsNotStoppedWhenTheRequestIsCalledOff() = runTest {
        withContext(Dispatchers.Default) {
            val asked = CompletableDeferred<Unit>()
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "lan-dev",
                    hostname = "dev-mac",
                    channel = RemoteConnectionChannel.DIRECT_HOST,
                    endpointUrl = "http://127.0.0.1:9",
                    isOnline = true,
                ),
                httpClientOverride = HttpClient(
                    MockEngine {
                        asked.complete(Unit)
                        awaitCancellation()
                    },
                ),
            )
            val store = OrchestrationAndSideChannelStore()
            store.seedFixture(
                overview = ConversationOverviewSnapshot(
                    backgroundTasks = listOf(BackgroundTaskItem("race", "Race test", "go test -race ./...", CortexStepStatus.IN_PROGRESS)),
                ),
            )
            fun status() = store.state.value.overview.backgroundTasks.single().status

            val stop = launch { store.cancelBackgroundTask(client, cascadeId = "cas-1", taskId = "race") }
            asked.await()
            assertEquals(CortexStepStatus.CANCELLED, status(), "Shown at once")

            stop.cancelAndJoin()
            assertEquals(CortexStepStatus.IN_PROGRESS, status(), "Nobody knows whether it stopped")
            assertNull(store.state.value.lastCapabilityError, "Going back is no error")
        }
    }
}
