package dev.antigravity.shared.domain

import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SendReconciliationAndPoolGovernanceTest {

    @Test
    fun ambiguousOnlineMidFlightFailuresDoNotSilentlyAutoQueueInOutbox() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        // Offline device always queues safely.
        assertTrue(store.shouldQueueSendFailureInOutbox(RuntimeException("offline"), isDeviceNetworkReachable = false))
        // Confirmed pre-execution / unreachable rejections queue safely.
        assertTrue(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.HttpError(503, "Selected Antigravity Desktop host is offline"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertTrue(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.HttpError(400, """[9,"tunnel not found",[["ErrorInfo",["INSTANCE_NOT_REGISTERED"]]]]"""),
                isDeviceNetworkReachable = true,
            ),
        )
        // StartCascade (non-idempotent new session) must NEVER auto-queue ambiguous online 502/504/tunnel drops.
        assertFalse(
            store.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRpcError.HttpError(502, "Bad Gateway"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertFalse(
            store.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRpcError.HttpError(504, "Gateway Timeout"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertFalse(
            store.shouldQueueOptimisticDraftStartFailureInOutbox(
                AntigravityRpcError.HttpError(503, "tunnel session closed"),
                isDeviceNetworkReachable = true,
            ),
        )
        // Existing-chat online timeouts & mid-flight tunnel drops must NOT silently auto-queue.
        assertFalse(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.HttpError(504, "ProxyCommand/SendUserCascadeMessage timed out"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertFalse(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.HttpError(503, "tunnel session closed"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertFalse(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.HttpError(408, "Request Timeout"),
                isDeviceNetworkReachable = true,
            ),
        )
        assertFalse(
            store.shouldQueueSendFailureInOutbox(
                AntigravityRpcError.Unauthorized("expired"),
                isDeviceNetworkReachable = true,
            ),
        )
    }

    @Test
    fun outboxBackoffScheduleIsRespectedByAutomaticReplayHooks() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        val futureRetryAt = currentTimeMillis() + 60_000L
        storage.enqueueOutbox(
            DurableOutboxEntry(
                id = "outbox-scheduled-1",
                cascadeId = "cas-live-1",
                kind = OutboxPayloadKind.USER_MESSAGE,
                messageText = "Hello",
                createdAtEpochMs = currentTimeMillis(),
                retryCount = 1,
                nextRetryAtEpochMs = futureRetryAt,
                clientMessageId = "msg-stable-1",
            ),
        )

        var shouldReplayInvocations = 0
        val replayed = store.replayPendingOutbox(
            client = null,
            promotePersistentFailureToRetry = false,
            incrementRetryOnSkippedUnreachable = true,
            respectRetrySchedule = true,
            shouldReplayEntry = {
                shouldReplayInvocations += 1
                false
            },
        )
        assertEquals(0, replayed)
        assertEquals(0, shouldReplayInvocations, "entry with future nextRetryAtEpochMs must not burn retry budget early")
        val stillPending = storage.loadPendingOutbox()
        assertEquals(1, stillPending.size)
        assertEquals(1, stillPending.first().retryCount, "retryCount must stay unchanged before backoff window elapses")
    }
}
