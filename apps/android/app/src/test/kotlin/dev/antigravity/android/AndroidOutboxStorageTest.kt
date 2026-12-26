package dev.antigravity.android

import dev.antigravity.android.core.platform.AndroidProjectionStorage
import dev.antigravity.shared.domain.DurableOutboxEntry
import dev.antigravity.shared.domain.OutboxPayloadKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidOutboxStorageTest {
    private val context = RuntimeEnvironment.getApplication()
    private val storage = AndroidProjectionStorage(context)
    private val queueFile = "pending_outbox.json"

    private fun entry(id: String) = DurableOutboxEntry(
        id = id,
        cascadeId = "demo-chat",
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = id,
    )

    @Test
    fun `a retried message goes ahead of the ones that waited for it`() = runTest {
        storage.enqueueOutbox(entry("a"))
        storage.enqueueOutbox(entry("b"))

        storage.enqueueOutboxFirst(entry("retried"))
        storage.enqueueOutboxFirst(entry("b"))

        assertEquals(listOf("b", "retried", "a"), AndroidProjectionStorage(context).loadPendingOutbox().map { it.id })
    }

    @Test
    fun `one unreadable message does not take the others with it`() = runTest {
        storage.enqueueOutbox(entry("a"))
        val intact = requireNotNull(storage.readText(queueFile))
        val stored = intact.dropLast(1) + """,{"id":"x","cascadeId":"c","kind":"FROM_THE_FUTURE"}]"""
        storage.writeText(queueFile, stored)

        storage.enqueueOutbox(entry("b"))

        assertEquals(listOf("a", "b"), storage.loadPendingOutbox().map { it.id })
        val copies = File(context.filesDir, "projections").listFiles().orEmpty().map { it.readText() }
        assertEquals(1, copies.count { it == stored })
    }
}
