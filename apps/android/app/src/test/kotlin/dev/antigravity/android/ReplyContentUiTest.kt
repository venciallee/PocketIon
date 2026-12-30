package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.antigravity.android.core.ui.components.AndroidMarkdownAstCache
import dev.antigravity.android.core.ui.components.ArtifactPreviewFileProvider
import dev.antigravity.android.core.ui.components.EmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonMarkdownDocumentLazyList
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What a reply is made of: words, code, tables and files, as `v2-ds-chat-render` draws them for Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ReplyContentUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class Copied : ClipboardManager {
        var text: String? = null
        override fun getText(): AnnotatedString? = text?.let(::AnnotatedString)
        override fun setText(annotatedString: AnnotatedString) {
            text = annotatedString.text
        }
    }

    private val copied = Copied()
    private var markdown by mutableStateOf("")

    private fun show(
        source: String,
        language: AppLanguage = AppLanguage.ENGLISH,
        host: EmbedHost? = null,
        resolver: (suspend (String) -> ResolvedEmbedResource?)? = null,
    ) {
        markdown = source
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppLanguage provides language,
                    LocalClipboardManager provides copied,
                    LocalEmbedHost provides host,
                    LocalEmbedResourceResolver provides resolver,
                ) {
                    Box(modifier = Modifier.width(412.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                        PocketIonMarkdownContentView(markdown = markdown)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun codeInASentenceStaysTheTextThatWasWritten() {
        show("Press `⌘K`, then run `go test -race ./...` twice. 先`refill()`再看。")
        composeRule.onNodeWithText("Press ⌘K, then run go test -race ./... twice. 先refill()再看。").assertIsDisplayed()
    }

    @Test
    fun aWordOfCodeMovesToTheNextLineWhole() {
        // The same words, once with room to spare and once with a chip that no longer fits: one line more, not a cut word.
        show("`limits`")
        val oneLine = composeRule.onNodeWithText("limits").getUnclippedBoundsInRoot().height
        markdown = "`" + "limits_".repeat(3) + "` `" + "limits_".repeat(3) + "` `" + "limits_".repeat(3) + "`"
        composeRule.waitForIdle()
        val wrapped = composeRule.onNodeWithText("limits_", substring = true).getUnclippedBoundsInRoot().height
        assertTrue("$wrapped should be more than one line of $oneLine", wrapped > oneLine + 12.dp)
    }

    @Test
    fun wideTableCountsItsColumnsAndExpands() {
        show(WIDE_TABLE)
        composeRule.onNodeWithTag("markdown-table-range").assertTextEquals("1–3 of 8 columns")
        composeRule.onNodeWithText("Expand").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-full-screen").assertIsDisplayed()
        // The heading over the table is its title.
        composeRule.onAllNodesWithText("Load test").assertCountEquals(2)
        composeRule.onNodeWithText("8 columns, 3 rows").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown-table-close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-full-screen").assertDoesNotExist()
    }

    @Test
    fun wideTableSaysWhereItIsAfterASwipe() {
        show(WIDE_TABLE, language = AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("展开").assertIsDisplayed()
        repeat(4) { composeRule.onNodeWithTag("markdown-table-track").performTouchInput { swipeLeft() } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-range").assertTextEquals("第 5–8 列，共 8 列")
        // The table moves as one, its names too.
        composeRule.onNodeWithTag("markdown-table-cell-1-0").assertIsNotDisplayed()
        composeRule.onNodeWithTag("markdown-table-header-cell-0").assertIsNotDisplayed()
        composeRule.onNodeWithTag("markdown-table-cell-1-7").assertIsDisplayed()
    }

    @Test
    fun tableThatFitsHasNothingToExpand() {
        show("| Tenant | Rate | p99 |\n|---|---|---|\n| acme | 2,000/s | 3.1 ms |\n| globex | 500/s | 2.4 ms |")
        composeRule.onNodeWithTag("markdown-table-card").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown-table-range").assertDoesNotExist()
        composeRule.onNodeWithText("Expand").assertDoesNotExist()
    }

    @Test
    fun wideTableOfTwoColumnsBecomesAList() {
        show(
            """
            | Change | Why |
            |---|---|
            | The lock comes first, then the clock | Two requests refilled at once, so one second was added twice |
            """.trimIndent(),
        )
        val title = composeRule.onNodeWithTag("markdown-table-cell-0-0").getUnclippedBoundsInRoot()
        val rest = composeRule.onNodeWithTag("markdown-table-cell-0-1").getUnclippedBoundsInRoot()
        assertTrue("the second column stands under the first", rest.top >= title.bottom)
        assertEquals(title.left.value, rest.left.value, 0.5f)
        composeRule.onNodeWithText("Expand").assertDoesNotExist()
    }

    @Test
    fun holdingATableCopiesAllOfIt() {
        show("| Tenant | Rate |\n|---|---|\n| acme | `2,000/s` |")
        composeRule.onNodeWithTag("markdown-table-card").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("markdown-table-copy").performClick()
        composeRule.waitForIdle()
        assertEquals("Tenant\tRate\nacme\t2,000/s", copied.text)
    }

    @Test
    fun codeSaysItsNameAndCopies() {
        show("```go\nif !ok { return }\n```")
        composeRule.onNodeWithText("go").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown-code-copy").performClick()
        composeRule.waitForIdle()
        assertEquals("if !ok { return }", copied.text)
    }

    @Test
    fun foldedPartOpensInPlace() {
        show("<details><summary>Why not in memory?</summary>\n\nSix pods each keep their own bucket.\n\n</details>")
        composeRule.onNodeWithText("Six pods", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("markdown-details-summary").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Six pods each keep their own bucket.").assertIsDisplayed()
    }

    @Test
    fun filesNextToEachOtherAreRowsOfOneSurfaceAndAreAskedForOnce() {
        val asked = ArrayList<String>()
        show(
            "<agent-embed src=\"file:///w/ratelimit.go\"></agent-embed>\n<agent-embed src=\"file:///w/limits.yaml\"></agent-embed>",
            resolver = { uri ->
                asked.add(uri)
                file(uri, "a\n".repeat(1840))
            },
        )
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Go · 1,840 lines").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodesWithTag("embed-file-row").assertCountEquals(2)
        composeRule.onNodeWithText("limits.yaml").assertIsDisplayed()
        // The reply goes on: nothing is asked for again.
        markdown += "\n\nDone."
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Done.").assertIsDisplayed()
        assertEquals(listOf("file:///w/ratelimit.go", "file:///w/limits.yaml"), asked.sortedDescending())
    }

    @Test
    fun pageOnAComputerThatIsOffSaysSoAndIsAskedForAgainOnlyOnRetry() {
        var asked = 0
        show(
            "<agent-embed src=\"file:///w/report.html\"></agent-embed>",
            host = EmbedHost(name = "MacBook Pro", isOnline = false),
            resolver = {
                asked += 1
                null
            },
        )
        composeRule.onNodeWithText("report.html").assertIsDisplayed()
        composeRule.onNodeWithText("On MacBook Pro, which is offline").assertIsDisplayed()
        assertEquals(1, asked)
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.waitForIdle()
        assertEquals(2, asked)
    }

    @Test
    fun nothingIsAskedForWhileATagIsStillWritten() {
        var asked = 0
        show(
            "Here it is.\n\n<agent-embed src=\"file:///w/report.html",
            resolver = {
                asked += 1
                null
            },
        )
        composeRule.onNodeWithText("Here it is.").assertIsDisplayed()
        assertEquals(0, asked)
    }

    @Test
    fun knownTagsReadLikeMarkdownAndOthersStayText() {
        show("<b>Bold</b>, H<sub>2</sub>O and Array<String> stay.")
        composeRule.onAllNodesWithText("Bold, H2O and Array<String> stay.").onFirst().assertIsDisplayed()
    }

    @Test
    fun markdownAstCachePeekPutAndClearWorkWithoutAndroidLruCache() {
        AndroidMarkdownAstCache.clearAll()
        val sample = "# Title\n\nParagraph with `code`."
        assertEquals(null, AndroidMarkdownAstCache.peek(sample))
        val parsed = AndroidMarkdownAstCache.parse(sample)
        assertTrue(parsed.isNotEmpty())
        assertEquals(parsed, AndroidMarkdownAstCache.peek(sample))
        AndroidMarkdownAstCache.clearAll()
        assertEquals(null, AndroidMarkdownAstCache.peek(sample))
    }

    @Test
    fun virtualizedMarkdownDocumentLazyListMountsOnlyVisibleSections() {
        val longDoc = buildString {
            appendLine("# Long Virtualized Document")
            for (i in 1..60) {
                appendLine()
                appendLine("## Section Marker $i")
                appendLine()
                appendLine("Body paragraph $i with `inlineToken$i` and enough prose to push later sections off screen.")
            }
        }
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Box(modifier = Modifier.width(412.dp).height(640.dp)) {
                    PocketIonMarkdownDocumentLazyList(
                        markdown = longDoc,
                        modifier = Modifier.fillMaxSize(),
                        header = {
                            item(key = "test-header") { Text("Document Header Banner") }
                        },
                        footer = {
                            item(key = "test-footer") { Text("Document Footer End") }
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Document Header Banner").assertIsDisplayed()
        composeRule.onNodeWithText("Section Marker 1").assertIsDisplayed()
        // Section 60 and footer must not be eagerly composed off-screen on Frame 0.
        composeRule.onAllNodesWithText("Section Marker 60").assertCountEquals(0)
        composeRule.onAllNodesWithText("Document Footer End").assertCountEquals(0)
    }

    @Test
    fun shareableFileProviderStripsUriFragmentsAndPreservesExtensions() {
        val context = RuntimeEnvironment.getApplication()
        val html = ArtifactPreviewFileProvider.writeShareableFile(
            context,
            "mcp_architecture_explorer.html#L693",
            "<h1>ok</h1>".encodeToByteArray(),
        )
        assertEquals("mcp_architecture_explorer.html", html.name)

        val docx = ArtifactPreviewFileProvider.writeShareableFile(
            context,
            "Report #1.docx",
            byteArrayOf(1, 2, 3),
        )
        assertEquals("Report #1.docx", docx.name)

        val dotfile = ArtifactPreviewFileProvider.writeShareableFile(
            context,
            "file:///w/.hidden#L1",
            byteArrayOf(1),
        )
        assertEquals("document.hidden", dotfile.name)

        show(
            "<agent-embed src=\"file:///w/mcp_architecture_explorer.html#L693\"></agent-embed>",
            host = EmbedHost(name = "MacBook Pro", isOnline = false),
            resolver = { null },
        )
        composeRule.onNodeWithText("mcp_architecture_explorer.html").assertIsDisplayed()
        composeRule.onAllNodesWithText("mcp_architecture_explorer.html#L693").assertCountEquals(0)
    }

    private fun file(uri: String, text: String) =
        ResolvedEmbedResource(uri = uri, mimeType = "text/plain", textContent = text, source = EmbedResourceSource.REMOTE_HOST)

    private companion object {
        val WIDE_TABLE = """
            ## Load test

            | Tenant | Rate | Burst | p50 | p95 | p99 | 429s | Errors |
            |---|---:|---:|---:|---:|---:|---:|---:|
            | acme | 2,000/s | 400 | 1.2 ms | 2.6 ms | 3.1 ms | 0.4% | 0 |
            | globex | 500/s | 100 | 1.0 ms | 1.9 ms | 2.4 ms | 0.1% | 0 |
            | initech | 200/s | 50 | 0.9 ms | 1.7 ms | 2.2 ms | 0% | 2 |
        """.trimIndent()
    }
}
