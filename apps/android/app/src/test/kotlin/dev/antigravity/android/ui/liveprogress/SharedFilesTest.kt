package dev.antigravity.android.ui.liveprogress

import dev.antigravity.android.ui.chat.LoadedAttachments
import dev.antigravity.shared.model.ComposerAttachmentChip
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared files and those picked with `+` are read at the same time. */
class SharedFilesTest {
    private val files = SharedFiles(awaitsSharedFiles = true)
    private val shared = CompletableDeferred<LoadedAttachments>()
    private val picked = CompletableDeferred<LoadedAttachments>()

    @Test
    fun thePickedFileIsReadFirst() = runBlocking {
        bothLoads {
            picked.complete(LoadedAttachments(listOf(chip("photo.png")), failedNames = listOf("huge.zip")))
            until { files.chips.isNotEmpty() }
            assertTrue("the shared file is still being read", files.isLoading)
            shared.complete(LoadedAttachments(listOf(chip("report.pdf")), failedNames = listOf("broken.png")))
        }
        assertEquals(listOf("photo.png", "report.pdf"), files.chips.map { it.label })
        assertEquals(listOf("huge.zip", "broken.png"), files.failedNames)
        assertFalse(files.isLoading)
    }

    @Test
    fun theSharedFileIsReadFirst() = runBlocking {
        bothLoads {
            shared.complete(LoadedAttachments(listOf(chip("report.pdf")), failedNames = listOf("broken.png")))
            until { files.chips.isNotEmpty() }
            assertTrue("the picked file is still being read", files.isLoading)
            picked.complete(LoadedAttachments(listOf(chip("photo.png")), failedNames = listOf("huge.zip")))
        }
        assertEquals(listOf("report.pdf", "photo.png"), files.chips.map { it.label })
        assertEquals(listOf("broken.png", "huge.zip"), files.failedNames)
        assertFalse(files.isLoading)
    }

    @Test
    fun aFileThatWasTakenAwayMeanwhileStaysAwayAndTwoOfOneNameAreToldApart() = runBlocking {
        bothLoads {
            shared.complete(LoadedAttachments(listOf(chip("a.png"), chip("b.png")), failedNames = emptyList()))
            until { files.chips.size == 2 }
            files.remove("id-a.png")
            picked.complete(LoadedAttachments(listOf(chip("b.png", id = "id-other")), failedNames = emptyList()))
        }
        assertEquals(listOf("b.png", "b-1.png"), files.chips.map { it.label })
        assertEquals("attachment://photo/id-other/b-1.png", files.chips.last().targetUri)
    }

    @Test
    fun aLoadThatIsCancelledDoesNotKeepSendOff() = runBlocking {
        val load = launch { files.addShared { shared.await() } }
        yield()
        assertTrue(files.isLoading)
        load.cancel()
        load.join()
        assertFalse(files.isLoading)
    }

    private suspend fun bothLoads(whileTheyRun: suspend () -> Unit) = coroutineScope {
        launch { files.addShared { shared.await() } }
        launch { files.addPicked { picked.await() } }
        yield()
        whileTheyRun()
    }

    private suspend fun until(isSo: () -> Boolean) = withTimeout(5_000L) { while (!isSo()) yield() }

    private fun chip(name: String, id: String = "id-$name") = ComposerAttachmentChip(
        id = id,
        kind = ComposerAttachmentChip.Kind.FILE_MENTION,
        label = name,
        targetUri = "attachment://photo/$id/$name",
    )
}
