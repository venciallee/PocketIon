package dev.antigravity.shared.domain

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoredOutboxTest {
    private class MemoryFiles : SyncFileBlobStore {
        val files = mutableMapOf<String, String>()
        override fun readTextSync(name: String): String? = files[name]
        override fun writeTextSync(name: String, content: String) { files[name] = content }
        override fun deleteSync(name: String) { files.remove(name) }
        override fun clearAllSync() = files.clear()
    }

    private val queueFile = "kmp_pending_outbox.json"
    private val failedFile = "kmp_failed_sends.json"

    private fun message(id: String) =
        """{"id":"$id","cascadeId":"demo-chat","kind":"USER_MESSAGE","messageText":"$id"}"""

    /** A kind that this version does not know, for example after going back to an older app version. */
    private val unreadable = """{"id":"x","cascadeId":"demo-chat","kind":"FROM_THE_FUTURE","messageText":"x"}"""

    private fun entry(id: String) = DurableOutboxEntry(
        id = id,
        cascadeId = "demo-chat",
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = id,
    )

    @Test
    fun `one unreadable message does not take the others with it`() = runTest {
        val files = MemoryFiles()
        val stored = "[${message("a")},$unreadable,${message("b")}]"
        files.files[queueFile] = stored

        val storage = FileBackedProjectionStorage(files)
        storage.enqueueOutbox(entry("c"))

        assertEquals(listOf("a", "b", "c"), FileBackedProjectionStorage(files).loadPendingOutbox().map { it.id })
        assertTrue(files.files.values.any { it == stored }, "what could not be read is kept in a copy")
    }

    @Test
    fun `a queue that cannot be read at all is kept in a copy`() = runTest {
        val files = MemoryFiles()
        files.files[queueFile] = "[{\"id\":\"a\",\"casc"

        FileBackedProjectionStorage(files).enqueueOutbox(entry("c"))

        assertEquals(listOf("c"), FileBackedProjectionStorage(files).loadPendingOutbox().map { it.id })
        assertTrue(files.files.values.any { it.startsWith("[{\"id\":\"a\",\"casc") })
    }

    @Test
    fun `one unreadable failed message does not take the others with it`() = runTest {
        val files = MemoryFiles()
        files.files[failedFile] = """[{"cascadeId":"one","stepIndex":1,"message":"First"},{"cascadeId":"two","message":[]}]"""

        val failed = FileBackedProjectionStorage(files).loadFailedSends()

        assertEquals(listOf("one"), failed.map { it.cascadeId })
    }

    @Test
    fun `an intact queue leaves no copy behind`() = runTest {
        val files = MemoryFiles()
        val storage = FileBackedProjectionStorage(files)
        storage.enqueueOutbox(entry("a"))

        FileBackedProjectionStorage(files).loadPendingOutbox()

        assertEquals(setOf(queueFile), files.files.keys)
    }
}
