package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.WorkspaceFileSearchResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The `@`, Files, and Folders lists show known rows first and never wait for the slowest host answer. */
class WorkspaceFileProgressTest {

    private val workspace = "file:///Users/dev/app"

    private class Host {
        var searchCalls = 0
        var readDirCalls = 0
        var searchGate: CompletableDeferred<Unit>? = null
        var readDirGate: CompletableDeferred<Unit>? = null
        var searchStatus = HttpStatusCode.OK
        var readDirStatus = HttpStatusCode.OK
        var searchPaths = listOf("src/Main.kt")
        var rootNames = listOf("README.md")
        var nowMs = 1_000_000L

        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "host-progress",
                hostname = "Dev-Mac",
                endpointUrl = "http://127.0.0.1:8787",
                channel = RemoteConnectionChannel.DIRECT_HOST,
            ),
            csrfToken = "csrf-test",
            httpClientOverride = HttpClient(
                MockEngine { request ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/SearchFiles") -> {
                            searchCalls += 1
                            searchGate?.await()
                            val files = searchPaths.joinToString(",") {
                                """{"path":"$it","displayName":"${it.substringAfterLast('/')}","uri":"file:///Users/dev/app/$it"}"""
                            }
                            respond("""{"files":[$files]}""", searchStatus, json)
                        }
                        path.endsWith("/ReadDir") -> {
                            readDirCalls += 1
                            readDirGate?.await()
                            val entries = rootNames.joinToString(",") {
                                """{"uri":"file:///Users/dev/app/$it","fileType":"FILE_TYPE_FILE"}"""
                            }
                            respond("""{"entries":[$entries]}""", readDirStatus, json)
                        }
                        else -> respond("{}", HttpStatusCode.OK, json)
                    }
                },
            ),
        ).apply { workspaceFileCacheClockMs = { nowMs } }
    }

    private fun WorkspaceFileSearchResult.paths() = files.map { it.path }

    @Test
    fun bareMentionShowsCachedRootAtOnceWhileSearchFilesIsStillRunning() = runTest {
        val host = Host()
        assertNotNull(host.client.browseWorkspaceDirectory(workspace, workspace, isPrewarm = true))

        val searchGate = CompletableDeferred<Unit>()
        host.searchGate = searchGate
        val firstPartial = CompletableDeferred<WorkspaceFileSearchResult>()
        val result = async {
            host.client.searchWorkspaceFilesWithProgress(
                query = "",
                workspaceUri = workspace,
                onPartialResult = { firstPartial.complete(it) },
            )
        }

        assertEquals(listOf("README.md"), firstPartial.await().paths())
        assertFalse(result.isCompleted, "The host search has not answered yet")

        searchGate.complete(Unit)
        val finished = result.await()
        assertEquals(listOf("README.md", "src/Main.kt"), finished.paths())
        assertEquals(listOf(false, true), finished.files.map { it.arrivedLate })
        assertEquals(1, host.readDirCalls, "The prewarmed listing is reused")
        host.client.close()
    }

    @Test
    fun coldBareMentionShowsWhicheverHostAnswerArrivesFirst() = runTest {
        val host = Host()
        val searchGate = CompletableDeferred<Unit>()
        host.searchGate = searchGate
        val firstPartial = CompletableDeferred<WorkspaceFileSearchResult>()
        val result = async {
            host.client.searchWorkspaceFilesWithProgress(
                query = "",
                workspaceUri = workspace,
                onPartialResult = { firstPartial.complete(it) },
            )
        }
        assertEquals(listOf("README.md"), firstPartial.await().paths())
        searchGate.complete(Unit)
        assertEquals(listOf("README.md", "src/Main.kt"), result.await().paths())

        // Opening `@` again right away shows every known row at once and reuses the root listing.
        val readDirCalls = host.readDirCalls
        val partials = mutableListOf<WorkspaceFileSearchResult>()
        val again = host.client.searchWorkspaceFilesWithProgress("", workspace) { partials += it }
        assertEquals(listOf("README.md", "src/Main.kt"), partials.first().paths())
        assertEquals(listOf("README.md", "src/Main.kt"), again.paths())
        assertTrue(again.files.none { it.arrivedLate })
        assertEquals(readDirCalls, host.readDirCalls)
        host.client.close()
    }

    @Test
    fun openingMentionAgainRightAwayShowsAHostErrorNextToTheKnownRows() = runTest {
        val host = Host()
        val shown = host.client.searchWorkspaceFilesWithProgress("", workspace) {}.paths()

        host.searchStatus = HttpStatusCode.InternalServerError
        val failed = host.client.searchWorkspaceFilesWithProgress("", workspace) {}
        assertEquals(shown, failed.paths())
        assertNotNull(failed.errorMessage, "A host error must not hide behind the last list")
        assertEquals(SheetListFailure.Kind.OTHER, failed.failure?.kind)
        host.client.close()
    }

    @Test
    fun refreshDropsDeletedFilesAndFailureKeepsKnownRowsWithTheError() = runTest {
        val host = Host()
        host.rootNames = listOf("README.md", "old.txt")
        val shown = host.client.searchWorkspaceFilesWithProgress("", workspace) {}.paths()
        assertEquals(setOf("README.md", "old.txt", "src/Main.kt"), shown.toSet())

        host.nowMs += 5 * 60_000L
        host.rootNames = listOf("README.md")
        val partials = mutableListOf<List<String>>()
        val refreshed = host.client.searchWorkspaceFilesWithProgress("", workspace) { partials += it.paths() }
        assertEquals(shown, partials.first())
        assertEquals(shown - "old.txt", refreshed.paths(), "Remaining rows keep their place")

        host.nowMs += 5 * 60_000L
        host.searchStatus = HttpStatusCode.Forbidden
        host.readDirStatus = HttpStatusCode.Forbidden
        val failed = host.client.searchWorkspaceFilesWithProgress("", workspace) {}
        assertEquals(shown - "old.txt", failed.paths())
        assertNotNull(failed.errorMessage, "An auth error must stay visible")
        assertEquals(SheetListFailure.Kind.SIGN_IN, failed.failure?.kind)
        host.client.close()
    }

    @Test
    fun typedQueryShowsKnownMatchesBeforeTheHostAnswers() = runTest {
        val host = Host()
        host.rootNames = listOf("README.md", "Package.swift")
        host.client.browseWorkspaceDirectory(workspace, workspace)
        host.searchPaths = listOf("docs/readme-old.md")
        val searchGate = CompletableDeferred<Unit>()
        host.searchGate = searchGate
        val firstPartial = CompletableDeferred<WorkspaceFileSearchResult>()
        val previous = listOf(
            dev.antigravity.shared.model.WorkspaceFileSearchItem("docs/reader.md", "reader.md", ""),
            dev.antigravity.shared.model.WorkspaceFileSearchItem("Makefile", "Makefile", ""),
        )
        val result = async {
            host.client.searchWorkspaceFilesWithProgress(
                query = "read",
                workspaceUri = workspace,
                previousFiles = previous,
                onPartialResult = { firstPartial.complete(it) },
            )
        }
        assertEquals(listOf("README.md", "docs/reader.md"), firstPartial.await().paths())
        searchGate.complete(Unit)
        assertEquals(listOf("docs/readme-old.md", "README.md"), result.await().paths())
        host.client.close()
    }

    @Test
    fun filesAndFoldersShowTheLastListingFirstAndKeepItWhenTheRefreshFails() = runTest {
        val host = Host()
        host.client.browseWorkspaceDirectory(workspace, workspace)
        host.nowMs += 5 * 60_000L

        host.rootNames = listOf("NEW.md")
        val readDirGate = CompletableDeferred<Unit>()
        host.readDirGate = readDirGate
        val cached = CompletableDeferred<WorkspaceFileSearchResult>()
        val refresh = async {
            host.client.browseWorkspaceDirectoryWithProgress(workspace, workspace) { cached.complete(it) }
        }
        assertEquals(listOf("README.md"), cached.await().paths())
        readDirGate.complete(Unit)
        assertEquals(listOf("NEW.md"), refresh.await()?.paths())

        host.nowMs += 5 * 60_000L
        host.readDirStatus = HttpStatusCode.Forbidden
        val failed = assertNotNull(host.client.browseWorkspaceDirectoryWithProgress(workspace, workspace) {})
        assertEquals(listOf("NEW.md"), failed.paths())
        assertNotNull(failed.errorMessage)

        // A listing from long ago is not shown as if it were current.
        host.nowMs += 60 * 60_000L
        host.readDirStatus = HttpStatusCode.OK
        var staleRows: WorkspaceFileSearchResult? = null
        host.client.browseWorkspaceDirectoryWithProgress(workspace, workspace) { staleRows = it }
        assertNull(staleRows)
        host.client.close()
    }
}
